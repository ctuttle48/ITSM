package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Desk {
  static final Set<String> terminal = Set.of("Canceled", "Rejected", "Closed");

  static JSONObject get(Db d, String id, boolean lock) throws SQLException {
    var row = d.one("select * from work where id=?" + (lock ? " for update" : ""), id);
    if (row == null) throw new Fault(404, "Record unavailable");
    return row;
  }

  static boolean staff(Db d, JSONObject r) {
    return d.staff(r.getString("team"), r.getString("kind"));
  }

  static boolean own(Db d, JSONObject r) {
    return d.actor.equals(r.getString("requester"));
  }

  static boolean visible(Db d, JSONObject r) {
    if (staff(d, r)) return true;
    var b = r.getJSONObject("data");
    return switch (r.getString("kind")) {
      case "INC", "REQ" -> own(d, r) || contains(b.optJSONArray("shared"), d.actor);
      case "KB" ->
          b.has("published")
              && !r.getString("state").equals("Retired")
              && (b.getJSONObject("published").optString("audience").equals("All")
                  || d.group(b.getJSONObject("published").optString("audience")));
      case "AST" -> d.actor.equals(b.optString("custodian"));
      default -> false;
    };
  }

  static JSONObject project(Db d, JSONObject r) throws SQLException {
    var result = copy(r);
    result.remove("legal_hold");
    result.remove("external_id");
    var b = result.getJSONObject("data");
    if (b.has("sla")) Clocks.advance(b.getJSONObject("sla"), d.now);
    boolean it = staff(d, r);
    if (r.getString("kind").equals("REQ") && own(d, r) && b.has("answers"))
      result.put("myAnswers", b.get("answers"));
    if (!it) {
      if (r.getString("kind").equals("KB")) {
        b = b.getJSONObject("published");
        result.put("title", b.getString("title")).put("state", "Published");
      } else
        b =
            take(
                b,
                "description",
                "affected",
                "impact",
                "urgency",
                "category",
                "location",
                "started",
                "sla",
                "resolution",
                "restored",
                "code",
                "item",
                "revision",
                "majorUpdate",
                "expected",
                "nextReview",
                "priorityReason",
                "reason",
                "next");
      result.put("data", b);
    }
    if (it && r.getString("kind").equals("REQ")) {
      b.put("answers", Catalog.answers(d, b));
      b.remove("plan");
    }
    result.put("mine", own(d, r)).put("it", it);
    return result;
  }

  static JSONObject detail(Db d, String id) throws SQLException {
    var r = get(d, id, false);
    allow(visible(d, r));
    var out = project(d, r);
    Progress.attach(d, r, out);
    if (r.getString("kind").equals("KB")) {
      d.run("insert into activity values(?,?,?,?)", id, d.now, d.actor, "view");
      if (!staff(d, r)) return out.put("links", arr()).put("replies", arr());
    }
    if (r.getString("kind").equals("CHG")) out.put("conflicts", Operations.conflicts(d, r));
    if (r.getString("kind").equals("AST") && staff(d, r))
      out.put("custody", d.rows("select * from custody where asset=? order by assigned desc", id));
    out.put(
        "replies",
        d.rows(
            """
            select c.*,f.id fileid,f.name from replies c left join files f on f.reply=c.id
            where c.record=? and (not c.private or ?) order by c.sent,c.id
            """,
            id,
            staff(d, r)));
    var replies = out.getJSONArray("replies");
    for (int i = replies.length() - 1; i >= 0; i--) {
      var note = replies.getJSONObject(i);
      if (!canReadFile(d, r, note.optString("field_key"))) replies.remove(i);
    }
    var links = arr();
    for (Object x :
        d.rows(
            "select w.*,e.relation from edges e join work w on w.id=case when e.src=? then e.dst"
                + " else e.src end where e.src=? or e.dst=?",
            id,
            id,
            id)) {
      var other = (JSONObject) x;
      if (visible(d, other))
        links.put(take(project(d, other), "id", "title", "state", "owner", "relation"));
    }
    out.put("links", links);
    if (r.getString("kind").equals("INC")) {
      var candidates = arr();
      for (Object item :
          d.rows(
              "select * from work where kind='INC' and id<>? and service=? and state not in"
                  + " ('Closed','Canceled') order by created desc",
              id,
              r.getString("service"))) {
        var other = (JSONObject) item;
        if (visible(d, other) && candidates.length() < 4)
          candidates.put(take(other, "id", "title"));
      }
      out.put("similar", candidates);
    }
    if (r.getString("kind").equals("REQ")) {
      out.put(
          "tasks",
          d.rows(
              "select title,team,status,mandatory,due from tasks where record=? order by id", id));
      out.put("approval", Progress.approval(d, id));
    }
    out.put(
        "survey",
        d.one(
                "select record from surveys where record=? and requester=? and invited is not null"
                    + " and score is null and expires>?",
                id,
                d.actor,
                d.now)
            != null);
    return out;
  }

  static boolean canReadFile(Db d, JSONObject r, String key) throws SQLException {
    if (key.isEmpty() || own(d, r)) return true;
    if (!staff(d, r) || !r.getString("kind").equals("REQ")) return false;
    return Catalog.answers(d, r.getJSONObject("data")).has(key);
  }

  static JSONObject suggest(Db d, JSONObject query) throws SQLException {
    var tips = arr();
    var duplicates = arr();
    String text = query.optString("q").strip();
    if (text.length() < 3) return obj("guides", tips, "incidents", duplicates);
    boolean kb = d.cfg("modules").optBoolean("KB");
    for (Object x :
        d.rows(
            """
            select * from work where kind in ('INC','KB') and
            (to_tsvector('english',title||' '||coalesce(data->'published'->>'article','')) @@ plainto_tsquery('english',?)
             or position(lower(?) in lower(title))>0) order by updated desc
            """,
            text,
            text)) {
      var row = (JSONObject) x;
      if (!visible(d, row)) continue;
      if (row.getString("kind").equals("KB")) {
        if (kb && tips.length() < 4 && row.getJSONObject("data").has("published"))
          tips.put(take(project(d, row), "id", "title"));
      } else if (duplicates.length() < 4 && !terminal.contains(row.getString("state")))
        duplicates.put(take(row, "id", "title"));
    }
    return obj("guides", tips, "incidents", duplicates);
  }

  static JSONObject list(Db d, JSONObject q) throws SQLException {
    var result = arr();
    String search = q.optString("q").toLowerCase(Locale.ROOT);
    int page = Math.max(0, q.optInt("page")), size = Math.clamp(q.optInt("size", 25), 1, 100);
    int count = 0;
    var enabled = d.cfg("modules");
    String sort =
        switch (q.optString("sort")) {
          case "priority" -> "priority,id";
          case "oldest" -> "created,id";
          default -> "updated desc,id";
        };
    for (Object row : d.rows("select * from work order by " + sort)) {
      var r = (JSONObject) row;
      if (!visible(d, r)) continue;
      if (r.getString("kind").equals("KB") && !staff(d, r) && !enabled.optBoolean("KB")) continue;
      var p = project(d, r);
      if (!Reports.filter(p, q)) continue;
      if (q.optString("view").equals("mine") && !Set.of("INC", "REQ").contains(r.getString("kind")))
        continue;
      if (!search.isEmpty()
          && !String.join(
                  " ",
                  p.getString("title"),
                  p.getString("id"),
                  p.getString("service"),
                  p.getJSONObject("data").optString("description"),
                  p.getJSONObject("data").optString("article"))
              .toLowerCase(Locale.ROOT)
              .contains(search)) continue;
      boolean match =
          switch (q.optString("view")) {
            case "mine" -> own(d, r);
            case "assigned" -> d.actor.equals(r.optString("owner"));
            case "unassigned" ->
                staff(d, r) && r.isNull("owner") && !terminal.contains(r.getString("state"));
            case "backlog" -> staff(d, r) && !terminal.contains(r.getString("state"));
            case "risk" -> Reports.atRisk(p);
            default -> true;
          };
      if (match && count++ / size == page) result.put(p);
    }
    if (count == 0 && !search.isBlank() && "KB".equals(q.optString("kind")))
      d.run("insert into activity values(null,?,?,?)", d.now, d.actor, "no results");
    return obj("rows", result, "total", count, "page", page);
  }

  static String route(Db d, JSONObject values) throws SQLException {
    var routes = d.cfg("routing");
    for (Object x : routes.getJSONArray("rules")) {
      var rule = (JSONObject) x;
      if (Clocks.matches(rule, values)) return rule.getString("team");
    }
    return routes.getString("fallback");
  }

  static void enabled(Db d, String kind) throws SQLException {
    check(d.cfg("modules").optBoolean(kind), "Module disabled");
  }

  static String create(Db d, JSONObject input, String key) throws SQLException {
    String kind = need(input, "kind");
    enabled(d, kind);
    if (Set.of("INC", "REQ").contains(kind)) allow(d.role("requester") || d.role("agent"));
    check(!key.isBlank() && key.length() <= 128, "Supply Idempotency-Key");
    String fp = hash(input.toString());
    d.one("select pg_advisory_xact_lock(hashtext(?))", d.actor + "/" + key);
    var existing =
        d.one("select record,fingerprint from commands where actor=? and key=?", d.actor, key);
    if (existing != null) {
      if (!fp.equals(existing.getString("fingerprint")))
        throw new Fault(409, "Submission key was already used");
      return existing.getString("record");
    }
    String id =
        kind + "-" + String.format("%06d", d.one("select nextval('work_seq') n").getLong("n"));
    var r =
        obj(
            "id",
            id,
            "kind",
            kind,
            "requester",
            d.actor,
            "priority",
            "P3",
            "service",
            input.optString("service", "Workplace"),
            "team",
            "Desk",
            "state",
            "New",
            "data",
            obj());
    if (kind.equals("INC")) {
      String service = need(input, "service");
      check(contains(d.cfg("organization").getJSONArray("services"), service), "Unknown service");
      String impact = need(input, "impact"), urgency = need(input, "urgency");
      String priority = d.cfg("priority").getJSONObject(impact).getString(urgency);
      var b =
          obj(
              "impact",
              impact,
              "urgency",
              urgency,
              "priorityReason",
              impact + " impact / " + urgency + " urgency",
              "description",
              need(input, "description"),
              "started",
              input.optString("started", d.now.toString()),
              "affected",
              d.actor,
              "location",
              d.profile.optString("location"),
              "category",
              input.optString("category", "Outage"));
      check(!time(b.getString("started")).isAfter(d.now), "Start time cannot be in the future");
      r.put("priority", priority)
          .put("title", need(input, "title"))
          .put("data", b)
          .put(
              "team",
              route(
                  d,
                  obj(
                      "service",
                      service,
                      "category",
                      b.getString("category"),
                      "location",
                      b.getString("location"))));
    } else if (kind.equals("REQ")) Catalog.init(d, r, input);
    else Operations.init(d, r, input);
    var b = r.getJSONObject("data");
    if (Set.of("INC", "REQ").contains(kind) && !r.getString("state").equals("Draft")) {
      var clock = Clocks.policy(d.cfg("sla"), copy(r).put("item", b.optString("item")));
      Clocks.start(clock, d.now);
      b.put("sla", clock);
    }
    check(r.getString("title").length() <= 180, "Title too long");
    d.run(
        "insert into"
            + " work(id,kind,title,requester,team,owner,service,state,priority,created,updated,data)"
            + " values(?,?,?,?,?,?,?,?,?,?,?,?)",
        id,
        kind,
        r.getString("title"),
        r.getString("requester"),
        r.getString("team"),
        r.opt("owner"),
        r.getString("service"),
        r.getString("state"),
        r.getString("priority"),
        d.now,
        d.now,
        b);
    d.run("insert into commands values(?,?,?,?)", d.actor, key, fp, id);
    d.audit(id, "create", "Submitted", null, snapshot(r));
    if (kind.equals("KB") && b.has("source"))
      d.run("insert into edges values(?,?,'explains',?)", id, b.getString("source"), d.now);
    if (kind.equals("INC") && input.has("asset")) {
      var asset = get(d, need(input, "asset"), false);
      allow(visible(d, asset) && Set.of("AST", "CI").contains(asset.getString("kind")));
      d.run("insert into edges values(?,?,'affects',?)", id, asset.getString("id"), d.now);
    }
    if (kind.equals("INC") && input.has("parent")) {
      var parent = get(d, need(input, "parent"), false);
      allow(
          visible(d, parent)
              && parent.getString("kind").equals("INC")
              && parent.getString("state").equals("Closed"));
      d.run("insert into edges values(?,?,'child of',?)", id, parent.getString("id"), d.now);
    }
    if (kind.equals("CHG"))
      d.run("insert into edges values(?,?,'affects',?)", id, b.getString("asset"), d.now);
    if (kind.equals("REQ")) {
      var saved = get(d, id, true);
      Catalog.begin(d, saved);
      save(d, saved, "submit", "Catalog intake", snapshot(r));
    }
    if (!r.getString("state").equals("Draft"))
      Messages.notify(d, r, "opened", r.getString("requester"), "1");
    return id;
  }

  static JSONObject snapshot(JSONObject r) {
    return take(r, "owner", "requester", "priority", "state", "team", "service", "version")
        .put(
            "fields",
            take(
                r.getJSONObject("data"),
                "major",
                "lead",
                "communications",
                "nextReview",
                "restored",
                "code",
                "item",
                "revision",
                "custodian",
                "scheduled",
                "next",
                "shared"));
  }

  static void save(Db d, JSONObject r, String action, String reason, JSONObject old)
      throws SQLException {
    var id = r.getString("id");
    int v = r.getInt("version") + 1;
    d.run(
        "update work set"
            + " state=?,owner=?,team=?,priority=?,service=?,title=?,data=?,version=?,updated=?"
            + " where id=?",
        r.getString("state"),
        r.opt("owner"),
        r.getString("team"),
        r.getString("priority"),
        r.getString("service"),
        r.getString("title"),
        r.getJSONObject("data"),
        v,
        d.now,
        id);
    r.put("version", v);
    d.audit(id, action, reason, old, snapshot(r));
    if (!old.getString("state").equals(r.getString("state")))
      Messages.notify(d, r, "status", r.getString("requester"), "" + v);
    if (terminal.contains(r.getString("state"))) {
      Catalog.closure(d, r);
      d.run(
          "update jobs set state='canceled' where state='waiting' and kind='reminder' and"
              + " payload->>'id'=?",
          id);
    }
  }

  static void version(JSONObject r, JSONObject input) {
    if (r.getInt("version") != input.optInt("version", -1))
      throw new Fault(409, "Record changed. Reload and try again.");
  }

  static void checkAgent(Db d, String actor, String team, String kind) throws SQLException {
    var p = d.person(actor);
    check(p != null && p.getBoolean("active"), "Unknown agent");
    var rights = p.getJSONObject("profile");
    check(
        contains(rights.optJSONArray("roles"), "agent")
            && contains(rights.optJSONArray("groups"), team)
            && contains(rights.optJSONArray("modules"), kind),
        "Agent is outside this queue");
  }

  static void act(Db d, String id, JSONObject input) throws SQLException {
    var r = get(d, id, true);
    allow(visible(d, r));
    version(r, input);
    var b = r.getJSONObject("data");
    var old = snapshot(r);
    String kind = r.getString("kind"), state = r.getString("state"), action = need(input, "action");
    String reason = input.optString("reason", action);
    if (action.equals("shareProgress") || action.equals("stopProgress")) {
      Progress.publish(d, r, input, action.equals("shareProgress"));
      return;
    }
    boolean it = staff(d, r);
    var clock = b.optJSONObject("sla");
    Messages.thresholds(d, r);
    if (Set.of("transfer", "priority", "hold", "cancel", "reject", "return", "reopen")
        .contains(action)) reason = need(input, "reason");
    if (action.equals("helpful")) {
      Operations.knowledge(d, r, input);
      return;
    }
    if (state.equals("Draft") && kind.equals("REQ"))
      allow(Set.of("submit", "cancel").contains(action));
    if (terminal.contains(state)
        && !(state.equals("Closed") && action.equals("reopen") && clock != null)
        && !(kind.equals("PRB") && action.equals("reopen"))
        && !Set.of("link", "followup").contains(action))
      throw new Fault(422, "This record is closed");
    if (Operations.kinds.contains(kind) && !Set.of("link", "reply", "note").contains(action)) {
      allow(it);
      Operations.act(d, r, input, action);
      save(d, r, action, reason, old);
      return;
    }
    switch (action) {
      case "link" -> {
        allow(it);
        var other = get(d, need(input, "target"), false);
        allow(visible(d, other));
        String relation = need(input, "relation");
        check(
            Set.of(
                    "child of",
                    "duplicate of",
                    "affects",
                    "runs on",
                    "depends on",
                    "supports",
                    "fixes",
                    "explains",
                    "related")
                .contains(relation),
            "Invalid relation");
        check(!id.equals(other.getString("id")), "Cannot link a record to itself");
        check(
            d.run(
                    "insert into edges values(?,?,?,?) on conflict do nothing",
                    id,
                    other.getString("id"),
                    relation,
                    d.now)
                == 1,
            "Already linked");
        reason = relation + " " + other.getString("id");
      }
      case "reply", "note" -> {
        allow(it || (action.equals("reply") && Set.of("REQ", "INC").contains(kind)));
        reply(d, r, take(input, "text", "file"), action.equals("note"));
        if (action.equals("reply")) {
          if (clock != null && it && !clock.has("firstAt")) clock.put("firstAt", d.now.toString());
          if (!it && state.equals("On hold") && clock.optBoolean("waiting")) resume(r);
          Messages.notify(
              d,
              r,
              "reply",
              it
                  ? r.getString("requester")
                  : r.optString("owner", d.cfg("organization").getString("escalate")),
              "" + r.getInt("version"));
        }
      }
      case "submit" -> {
        allow(own(d, r) && kind.equals("REQ") && Set.of("Draft", "Clarification").contains(state));
        enabled(d, "REQ");
        if (state.equals("Draft")) {
          Catalog.init(
              d, r, obj("item", b.getString("item"), "answers", input.getJSONObject("answers")));
          b = r.getJSONObject("data");
          var c = Clocks.policy(d.cfg("sla"), copy(r).put("item", b.getString("item")));
          Clocks.start(c, d.now);
          b.put("sla", c);
        } else reply(d, r, obj("text", need(input, "text")), false);
        Catalog.begin(d, r);
      }
      case "fulfill" -> {
        allow(it && kind.equals("REQ"));
        Catalog.fulfill(d, r, input);
      }
      case "claim", "transfer" -> {
        allow(it && Set.of("INC", "REQ").contains(kind));
        String team = action.equals("claim") ? r.getString("team") : need(input, "team");
        String owner = action.equals("claim") ? d.actor : need(input, "owner");
        if (action.equals("claim")) check(r.isNull("owner"), "Already assigned");
        checkAgent(d, owner, team, kind);
        r.put("team", team).put("owner", owner);
        if (state.equals("New")) r.put("state", "Assigned");
        Messages.notify(d, r, "assigned", owner, "" + r.getInt("version"));
      }
      case "share" -> {
        allow(it && Set.of("INC", "REQ").contains(kind));
        String contact = need(input, "contact");
        check(d.person(contact) != null, "Unknown contact");
        b.append("shared", contact);
        reason = need(input, "reason");
      }
      case "hold" -> {
        allow(it && Set.of("In progress", "In fulfillment", "Assigned").contains(state));
        check(time(need(input, "nextReview")).isAfter(d.now), "Choose a future review");
        b.put("prior", state).put("nextReview", input.getString("nextReview")).put("next", reason);
        clock.put("waiting", input.optBoolean("requesterWait"));
        r.put("state", "On hold");
      }
      case "resume" -> {
        allow(it && state.equals("On hold"));
        resume(r);
      }
      case "cancel" -> {
        allow((own(d, r) || it) && Set.of("INC", "REQ").contains(kind));
        b.put("reason", reason);
        r.put("state", "Canceled");
      }
      case "confirm" -> {
        allow(own(d, r) && Set.of("Resolved", "Fulfilled").contains(state));
        r.put("state", "Closed");
      }
      case "reopen" -> {
        allow((it || own(d, r)) && Set.of("Resolved", "Fulfilled", "Closed").contains(state));
        if (state.equals("Closed")) {
          check(
              !d.now.isAfter(
                  time(r.getString("updated"))
                      .plusSeconds(d.cfg("organization").getLong("reopenDays") * 86400)),
              "Reopening period has elapsed");
          check(
              d.one("select record from surveys where record=? and invited is not null", id)
                  == null,
              "Feedback already issued. Open a follow-up.");
          d.run("delete from surveys where record=? and invited is null", id);
        }
        Clocks.reopen(clock, d.now);
        b.put("reopens", b.optInt("reopens") + 1).put("reason", reason);
        r.put("state", kind.equals("INC") ? "In progress" : "In fulfillment");
      }
      default -> {
        allow(it);
        if (kind.equals("INC")) incident(d, r, input, action);
        else throw new Fault(422, "Unknown action");
      }
    }
    save(d, r, action, reason, old);
  }

  static void resume(JSONObject r) {
    var b = r.getJSONObject("data");
    r.put("state", b.getString("prior"));
    b.getJSONObject("sla").put("waiting", false);
    b.remove("nextReview");
    b.remove("next");
  }

  static void incident(Db d, JSONObject r, JSONObject in, String action) throws SQLException {
    var b = r.getJSONObject("data");
    String state = r.getString("state");
    switch (action) {
      case "priority" -> {
        String p = need(in, "priority");
        check(p.matches("P[1-4]"), "Invalid priority");
        var c = b.getJSONObject("sla");
        c.append(
            "adjustments",
            take(c, "rule", "calendar", "firstDue", "finishDue")
                .put("at", d.now.toString())
                .put("reason", need(in, "reason")));
        r.put("priority", p);
        b.put("priorityReason", need(in, "reason"));
        var policy = Clocks.policy(d.cfg("sla"), r);
        c.put("rule", policy.get("rule")).put("calendar", policy.get("calendar"));
        for (String name : List.of("first", "finish")) {
          if (c.has(name + "At")) continue;
          long remaining = c.getJSONObject("rule").getLong(name) * 60 - c.getLong(name);
          c.put(
              name + "Due",
              remaining <= 0
                  ? d.now.toString()
                  : Instant.ofEpochSecond(
                          Clocks.shift(c.getJSONObject("calendar"), d.now, null, remaining))
                      .toString());
        }
        Messages.thresholds(d, r);
      }
      case "start" -> {
        allow(state.equals("Assigned") && r.optString("owner").equals(d.actor));
        r.put("state", "In progress");
      }
      case "major" -> {
        checkAgent(d, need(in, "lead"), r.getString("team"), "INC");
        checkAgent(d, need(in, "communications"), r.getString("team"), "INC");
        check(time(need(in, "deadline")).isAfter(d.now), "Invalid update deadline");
        b.put("major", true)
            .put("lead", in.getString("lead"))
            .put("communications", in.getString("communications"))
            .put("deadline", in.getString("deadline"));
      }
      case "draftUpdate" -> {
        allow(d.actor.equals(b.optString("communications")));
        b.put("draftUpdate", need(in, "text")).put("draftBy", d.actor);
      }
      case "approveUpdate" -> {
        allow(d.actor.equals(b.optString("lead")) && !d.actor.equals(b.optString("draftBy")));
        b.put("majorUpdate", need(b, "draftUpdate"));
        b.remove("draftUpdate");
        Messages.notify(d, r, "major", r.getString("requester"), "" + r.getInt("version"));
        for (Object person : b.optJSONArray("shared", new JSONArray()))
          Messages.notify(d, r, "major", person.toString(), "" + r.getInt("version"));
      }
      case "resolve" -> {
        check(state.equals("In progress"), "Start work first");
        String restored = in.optString("restored", d.now.toString());
        check(
            !time(restored).isAfter(d.now)
                && !time(restored).isBefore(time(b.getString("started"))),
            "Invalid restoration time");
        if (b.optBoolean("major")) {
          check(
              d.person(need(in, "actionOwner")) != null && time(need(in, "due")).isAfter(d.now),
              "Review needs an owner and deadline");
          b.put(
              "review",
              obj(
                  "action",
                  need(in, "review"),
                  "owner",
                  in.getString("actionOwner"),
                  "due",
                  in.getString("due")));
        }
        b.put("restored", restored)
            .put("code", need(in, "code"))
            .put("resolution", need(in, "resolution"));
        if (!b.getJSONObject("sla").has("firstAt"))
          b.getJSONObject("sla").put("firstAt", d.now.toString());
        b.getJSONObject("sla").put("finishAt", d.now.toString());
        r.put("state", "Resolved");
      }
      default -> throw new Fault(422, "Invalid incident action");
    }
  }

  static void reply(Db d, JSONObject r, JSONObject in, boolean internal) throws SQLException {
    var id = r.getString("id");
    d.run(
        "insert into replies(record,actor,sent,private,body,field_key) values(?,?,?,?,?,?)",
        id,
        d.actor,
        d.now,
        internal,
        need(in, "text"),
        in.opt("fieldKey"));
    if (in.has("file")) {
      var f = in.getJSONObject("file");
      var name = need(f, "name");
      check(
          name.matches("[a-zA-Z0-9 _.-]{1,100}\\.(txt|png|pdf|jpg)"),
          "Use a text, PNG, JPEG or PDF file");
      byte[] bytes = Base64.getDecoder().decode(f.getString("content"));
      check(
          bytes.length > 0 && bytes.length <= d.cfg("organization").getInt("fileKB") * 1024,
          "Invalid file size");
      d.run(
          "insert into files values(?,?,currval('replies_id_seq'),?,?,?,?)",
          UUID.randomUUID(),
          id,
          name,
          bytes,
          d.now,
          in.opt("fieldKey"));
    }
  }

  static void tick(Db d, String id) throws SQLException {
    var r = get(d, id, true);
    if (terminal.contains(r.getString("state"))) return;
    var old = snapshot(r);
    var b = r.getJSONObject("data");
    var clock = b.optJSONObject("sla");
    if (clock == null && !r.getString("kind").equals("CHG")) return;
    Messages.thresholds(d, r);
    if (clock != null
        && b.optBoolean("major")
        && b.has("deadline")
        && time(b.getString("deadline")).isBefore(d.now)
        && !clock.has("finishAt"))
      Messages.notify(
          d, r, "reminder", b.getString("communications"), "major" + b.getString("deadline"));
    if (b.has("nextReview") && !time(b.getString("nextReview")).isAfter(d.now))
      Messages.notify(
          d,
          r,
          "reminder",
          r.optString("owner", d.cfg("organization").getString("escalate")),
          "review" + b.getString("nextReview"));
    var pending = d.one("select * from approvals where record=? and status='Pending'", id);
    if (pending != null) {
      int stage = pending.getInt("stage");
      if (!time(pending.getString("deadline")).isAfter(d.now))
        Messages.notify(
            d, r, "reminder", d.cfg("approvals").getString("fallback"), "timeout" + stage);
      var step =
          b.getJSONObject("plan").getJSONArray("stages").getJSONObject(b.getInt("stepIndex"));
      long interval =
          Math.max(
              3600,
              3600
                  * step.optLong("reminderHours", d.cfg("notifications").getLong("reminderHours")));
      long n = Duration.between(time(pending.getString("opened")), d.now).toSeconds() / interval;
      if (n > 0)
        for (Object x :
            d.rows(
                "select voter from seats where record=? and stage=? and decision is null",
                id,
                stage))
          Messages.notify(d, r, "reminder", ((JSONObject) x).getString("voter"), stage + "/" + n);
    }
    if (clock == null) return;
    if (r.getString("state").equals("In fulfillment")) {
      var groups = d.cfg("organization").getJSONObject("groups");
      long interval = Math.max(3600, 3600 * d.cfg("notifications").getLong("reminderHours"));
      for (Object item :
          d.rows(
              "select * from tasks where record=? and status in ('Ready','Failed') and due<=?",
              id,
              d.now)) {
        var task = (JSONObject) item;
        long n = Duration.between(time(task.getString("due")), d.now).toSeconds() / interval;
        Messages.notify(
            d,
            r,
            "reminder",
            groups.optString(task.getString("team")),
            "task/" + task.getLong("id") + "/" + n);
      }
    }
    if (clock.has("finishAt")
        && !d.now.isBefore(
            time(clock.getString("finishAt"))
                .plusSeconds(d.cfg("organization").getLong("autoCloseHours") * 3600))) {
      r.put("state", "Closed");
      save(d, r, "autoClose", "Confirmation period elapsed", old);
    } else d.run("update work set data=? where id=?", b, id);
  }
}
