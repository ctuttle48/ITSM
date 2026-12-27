package desk;

import static desk.Db.*;

import java.sql.SQLException;
import java.util.*;
import org.json.*;

/** Customer-facing milestones are a projection of transitions, never the full audit log. */
final class Progress {
  private static final Set<String> tickets = Set.of("INC", "REQ");

  private static JSONArray stages(Db d, String id) throws SQLException {
    return d.rows(
        """
        select following->>'state' state,at from history
        where object_id=? and following->>'state' is not null
          and following->>'state' is distinct from previous->>'state'
        order by seq
        """,
        id);
  }

  static void attach(Db d, JSONObject r, JSONObject out) throws SQLException {
    String kind = r.getString("kind"), id = r.getString("id");
    if (!tickets.contains(kind) && !kind.equals("CHG")) return;
    out.put("stages", stages(d, id));
    if (tickets.contains(kind)) {
      out.put("changes", updates(d, id));
    } else if (Desk.staff(d, r)) {
      var targets = arr();
      for (Object x :
          d.rows(
              "select w.id,w.kind,w.team from work w join change_updates u on w.id=u.ticket where"
                  + " change_id=? and active order by w.id",
              id)) {
        var target = (JSONObject) x;
        if (Desk.staff(d, target)) targets.put(target.getString("id"));
      }
      out.put("publishedTo", targets);
      out.put("approval", approval(d, id));
    }
  }

  static JSONObject approval(Db d, String id) throws SQLException {
    return d.one(
        """
        select a.required,a.deadline, (select count(*) from seats s
          where s.record=a.record and s.stage=a.stage and s.decision='Approve') votes
        from approvals a where a.record=? and a.status='Pending'
        """,
        id);
  }

  static JSONArray updates(Db d, String ticket) throws SQLException {
    var rows = arr();
    if (!d.cfg("modules").optBoolean("CHG")) return rows;
    for (Object x :
        d.rows(
            """
            select t.id ticket, c.id,c.kind,c.state,c.data->>'start' as start_at,c.data->>'end' as end_at
            from change_updates u join work t on t.id=u.ticket join work c on c.id=u.change_id
            where u.active and t.kind in ('INC','REQ') and c.kind='CHG'
            and (t.requester=? or t.data->'shared' @> ?::jsonb)
            and (?::text is null or t.id=?) order by c.updated desc,t.id
            """,
            d.actor,
            arr(d.actor),
            ticket,
            ticket)) {
      var row = (JSONObject) x;
      var safe =
          take(row, "ticket", "id", "kind", "state").put("stages", stages(d, row.getString("id")));
      if (Set.of("Scheduled", "Implementing", "Validation", "Review", "Closed", "Failed")
          .contains(row.getString("state")))
        safe.put("window", obj("start", row.get("start_at"), "end", row.get("end_at")));
      rows.put(safe);
    }
    return rows;
  }

  // Called with the change locked and its expected version already checked.
  static void publish(Db d, JSONObject change, JSONObject input, boolean active)
      throws SQLException {
    allow(change.getString("kind").equals("CHG") && Desk.staff(d, change));
    if (active) Desk.enabled(d, "CHG");
    String id = change.getString("id"),
        ticket = need(input, "ticket"),
        reason = need(input, "reason");
    var t = Desk.get(d, ticket, false);
    allow(tickets.contains(t.getString("kind")) && Desk.staff(d, t));
    int written =
        active
            ? d.run(
                """
                insert into change_updates(change_id,ticket,active,changed) values(?,?,true,?)
                on conflict(change_id,ticket) do update set active=true, changed=excluded.changed
                where not change_updates.active
                """,
                id,
                ticket,
                d.now)
            : d.run(
                "update change_updates set active=false,changed=? where change_id=? and ticket=?"
                    + " and active",
                d.now,
                id,
                ticket);
    check(written == 1, active ? "Progress is already shared" : "No active progress link");
    d.run("update work set version=version+1 where id=?", id);
    d.audit(
        id,
        active ? "shareProgress" : "stopProgress",
        reason,
        obj("ticket", ticket, "active", !active),
        obj("ticket", ticket, "active", active));
  }

  static JSONObject calendar(Db d) throws SQLException {
    allow(d.role("agent") && contains(d.profile.optJSONArray("modules"), "CHG"));
    var cfg = d.cfg("change");
    var windows = arr();
    for (String key : List.of("maintenance", "blackouts", "freezes")) {
      for (Object w : cfg.getJSONArray(key))
        windows.put(take((JSONObject) w, "name", "service", "start", "end").put("type", key));
    }
    return obj(
        "rows",
        Operations.calendar(d),
        "windows",
        windows,
        "policy",
        cfg.optBoolean("block") ? "Block" : "Warn");
  }
}
