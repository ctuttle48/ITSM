package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Catalog {
  static boolean eligible(Db d, JSONObject def) {
    return !def.has("department")
        || def.optString("department").isBlank()
        || def.getString("department").equals(d.profile.optString("department"));
  }

  static boolean show(JSONObject field, JSONObject answers) {
    return !field.has("when")
        || field.optString("when").isBlank()
        || Objects.equals(answers.opt(field.getString("when")), field.opt("equals"));
  }

  static boolean access(Db d, JSONObject f, String key) {
    if (!f.has(key)) return true;
    for (Object group : f.getJSONArray(key)) if (d.group(group.toString())) return true;
    return false;
  }

  static JSONObject definition(Db d, String item) throws SQLException {
    var row = d.one("select * from catalog where item=? and status='Published'", item);
    allow(row != null && eligible(d, row.getJSONObject("definition")));
    return row;
  }

  static void validate(Db d, JSONObject def) throws SQLException {
    need(def, "name");
    need(def, "service");
    var teams = d.cfg("organization").getJSONObject("groups");
    check(teams.has(need(def, "team")) && def.getInt("hours") > 0, "A team and hours are required");
    var keys = new HashSet<String>();
    var options = new HashMap<String, JSONArray>();
    for (String list : List.of("fields", "stages", "tasks")) {
      for (Object o : def.getJSONArray(list)) {
        var f = (JSONObject) o;
        String when = f.optString("when");
        if (!when.isBlank()) {
          check(
              keys.contains(when) && f.has("equals"), "Conditions must reference a previous field");
          if (options.containsKey(when))
            check(contains(options.get(when), f.get("equals")), "Unreachable condition");
        }
        if (list.equals("fields")) {
          String key = need(f, "name");
          check(
              key.matches("[a-zA-Z][a-zA-Z0-9_]{0,39}") && keys.add(key),
              "Invalid or duplicate field");
          need(f, "label");
          check(
              Set.of(
                      "number",
                      "date",
                      "dropdown",
                      "checkbox",
                      "text",
                      "user",
                      "asset",
                      "attachment")
                  .contains(need(f, "type")),
              "Invalid field type");
          if (f.getString("type").equals("dropdown")) {
            check(!f.getJSONArray("options").isEmpty(), "Missing choices");
            options.put(key, f.getJSONArray("options"));
          }
          if (f.getString("type").equals("checkbox")) options.put(key, arr(false, true));
        } else if (list.equals("tasks")) {
          need(f, "name");
          check(teams.has(need(f, "team")), "Missing task owner");
        } else {
          check(f.optBoolean("manager") || f.has("group") || f.has("voters"), "Missing approver");
          check(
              f.optDouble("percent", 100) > 0
                  && f.optDouble("percent", 100) <= 100
                  && f.optInt("count", 1) > 0,
              "Invalid approval threshold");
          check(
              Set.of("first", "impossible").contains(f.optString("reject", "first")),
              "Invalid rejection rule");
          if (f.has("group")) check(teams.has(need(f, "group")), "Unknown approval group");
          if (f.has("timeoutHours"))
            check(f.getInt("timeoutHours") > 0, "Enter a positive timeout");
          if (f.has("reminderHours"))
            check(f.getInt("reminderHours") > 0, "Enter a positive reminder interval");
        }
      }
    }
    check(!def.getJSONArray("tasks").isEmpty(), "Add a fulfillment step");
  }

  static JSONObject publish(Db d, JSONObject in) throws SQLException {
    allow(d.role("admin"));
    String item = need(in, "item"), mode = need(in, "mode");
    check(item.matches("[a-z][a-z0-9-]*"), "Use a lowercase item key");
    var def = in.getJSONObject("definition");
    if (!mode.equals("draft")) validate(d, def);
    if (mode.equals("preview"))
      return obj("valid", true, "steps", steps(def, in.optJSONObject("answers", obj())));
    d.one("select pg_advisory_xact_lock(hashtext(?))", item);
    int last =
        d.one("select coalesce(max(revision),0) n from catalog where item=?", item).getInt("n");
    if (last != in.optInt("revision")) throw new Fault(409, "Reload the workflow version");
    var old = d.one("select * from catalog where item=? and status='Published'", item);
    check(Set.of("retire", "draft", "publish").contains(mode), "Invalid mode");
    if (!mode.equals("draft"))
      d.run("update catalog set status='Retired' where item=? and status='Published'", item);
    if (!mode.equals("retire"))
      d.run(
          "insert into catalog values(?,?,?,?)",
          item,
          last + 1,
          mode.equals("publish") ? "Published" : "Draft",
          def);
    d.audit(
        "catalog/" + item,
        mode,
        need(in, "reason"),
        old,
        obj("revision", last + 1, "definition", def));
    return obj("saved", true);
  }

  static JSONObject steps(JSONObject def, JSONObject answers) {
    var result = obj();
    for (String key : List.of("stages", "tasks")) {
      var rows = arr();
      for (Object o : def.getJSONArray(key)) if (show((JSONObject) o, answers)) rows.put(o);
      result.put(key, rows);
    }
    return result;
  }

  static void init(Db d, JSONObject r, JSONObject input) throws SQLException {
    String item = need(input, "item");
    var row = definition(d, item);
    var def = row.getJSONObject("definition");
    var values = input.getJSONObject("answers");
    var answers = obj();
    for (Object val : def.getJSONArray("fields")) {
      var f = (JSONObject) val;
      String key = f.getString("name");
      if (!show(f, answers) || !access(d, f, "edit")) continue;
      if (values.isNull(key) || values.optString(key).isBlank()) {
        check(
            !f.optBoolean("required") || input.optBoolean("draft"),
            "Provide " + f.getString("label"));
        continue;
      }
      var v = values.get(key);
      String text = v.toString();
      if (input.optBoolean("draft") && f.getString("type").equals("attachment")) continue;
      switch (f.getString("type")) {
        case "dropdown" -> check(contains(f.getJSONArray("options"), v), "Invalid choice");
        case "date" -> LocalDate.parse(text);
        case "checkbox" -> check(v instanceof Boolean, "Expected checkbox");
        case "number" ->
            check(
                v instanceof Number n
                    && n.doubleValue() >= f.optDouble("min", -1e10)
                    && n.doubleValue() <= f.optDouble("max", 1e10),
                "Out of range");
        case "user" ->
            check(d.person(text) != null && d.person(text).getBoolean("active"), "Unknown user");
        case "asset" -> {
          var asset = Desk.get(d, text, false);
          allow(
              asset.getString("kind").equals("AST")
                  && (Desk.visible(d, asset)
                      || d.actor.equals(asset.getJSONObject("data").optString("custodian"))));
        }
        case "attachment" -> check(v instanceof JSONObject, "File required");
        default ->
            check(v instanceof String && text.length() <= f.optInt("max", 1000), "Invalid text");
      }
      answers.put(key, v);
    }
    if (input.has("onBehalf")) {
      allow(d.role("onBehalf"));
      var user = d.person(need(input, "onBehalf"));
      allow(
          user != null
              && user.getBoolean("active")
              && def.optString("department", user.getJSONObject("profile").optString("department"))
                  .equals(user.getJSONObject("profile").optString("department")));
      r.put("requester", input.getString("onBehalf"));
    }
    var plan = steps(def, answers);
    check(!plan.getJSONArray("tasks").isEmpty(), "No fulfillment branch matches");
    r.put("team", def.getString("team"))
        .put("title", def.getString("name"))
        .put("service", def.getString("service"))
        .put("state", input.optBoolean("draft") ? "Draft" : "Submitted")
        .put(
            "data",
            obj(
                "item",
                item,
                "revision",
                row.getInt("revision"),
                "answers",
                answers,
                "plan",
                plan,
                "expected",
                def.getInt("hours")));
  }

  static void begin(Db d, JSONObject r) throws SQLException {
    var b = r.getJSONObject("data");
    if (!d.actor.equals(r.getString("requester"))
        && d.role("onBehalf")
        && !contains(b.optJSONArray("shared"), d.actor)) b.append("shared", d.actor);
    if (r.getString("state").equals("Draft")) return;
    var answers = b.getJSONObject("answers");
    for (String key : answers.keySet()) {
      if (answers.optJSONObject(key) != null) {
        Desk.reply(
            d,
            r,
            obj("text", "Request attachment", "fieldKey", key, "file", answers.getJSONObject(key)),
            false);
        answers.put(key, "Attached");
      }
    }
    next(d, r, 0);
  }

  static void next(Db d, JSONObject r, int index) throws SQLException {
    String id = r.getString("id");
    var b = r.getJSONObject("data");
    var plan = b.getJSONObject("plan");
    var stages = plan.getJSONArray("stages");
    if (index < stages.length()) {
      var stage = stages.getJSONObject(index);
      var names = new LinkedHashSet<String>();
      if (stage.optBoolean("manager")) {
        String manager =
            d.person(r.getString("requester")).getJSONObject("profile").optString("manager");
        if (!manager.isBlank()) names.add(manager);
      }
      for (Object x : stage.optJSONArray("voters", arr())) names.add(x.toString());
      if (stage.has("group"))
        for (Object x :
            d.rows(
                "select id from people where profile->'groups' @> ?::jsonb",
                arr(stage.getString("group")))) names.add(((JSONObject) x).getString("id"));
      for (String name : new HashSet<>(names)) {
        var p = d.person(name);
        if (p == null
            || !p.getBoolean("active")
            || !contains(p.getJSONObject("profile").optJSONArray("roles"), "approve")
            || r.getString("kind").equals("CHG")
                && !contains(
                    p.getJSONObject("profile").optJSONArray("roles"),
                    b.optString("type").equals("Emergency") ? "emergency" : "reviewer")
            || name.equals(r.getString("requester"))
            || name.equals(b.optString("implementer"))) names.remove(name);
      }
      var cfg = d.cfg("approvals");
      if (names.isEmpty()) {
        String fallback = cfg.getString("fallback");
        if (!fallback.equals(r.getString("requester"))
            && !fallback.equals(b.optString("implementer"))) names.add(fallback);
        d.audit(id, "escalate", "No eligible approvers", null, obj("fallback", fallback));
      }
      for (Object requiredVoter : stage.optJSONArray("required", arr()))
        check(names.contains(requiredVoter.toString()), "Required voter unavailable");
      int required =
          stage.optInt(
              "count", (int) Math.ceil(names.size() * stage.optDouble("percent", 100) / 100));
      check(required > 0 && required <= names.size(), "No valid approval quorum");
      int round =
          d.one("select coalesce(max(stage),0)+1 n from approvals where record=?", id).getInt("n");
      b.put("stage", round).put("stepIndex", index);
      d.run(
          "insert into approvals values(?,?,?,'Pending',?,?,null)",
          id,
          round,
          required,
          d.now,
          d.now.plusSeconds(stage.optLong("timeoutHours", cfg.getLong("timeoutHours")) * 3600));
      for (String name : names) {
        d.run("insert into seats(record,stage,voter) values(?,?,?)", id, round, name);
        Messages.notify(d, r, "approval", name, "" + round);
      }
      r.put("state", r.getString("kind").equals("CHG") ? "Approval" : "Awaiting approval");
    } else if (r.getString("kind").equals("CHG")) {
      r.put("state", "Approved");
      b.put("approvedAt", d.now.toString());
    } else {
      r.put("state", "In fulfillment");
      Long previous = null;
      for (Object o : plan.getJSONArray("tasks")) {
        var task = (JSONObject) o;
        Long prior = task.optBoolean("sequential") ? previous : null;
        d.run(
            "insert into"
                + " tasks(record,title,team,status,mandatory,requires_asset,requires_evidence,due,prior)"
                + " values(?,?,?,?,?,?,?,?,?)",
            id,
            task.getString("name"),
            task.getString("team"),
            prior == null ? "Ready" : "Waiting",
            task.optBoolean("mandatory", true),
            task.optBoolean("asset"),
            task.optBoolean("evidence"),
            d.now.plusSeconds(b.getLong("expected") * 3600),
            prior);
        previous = d.one("select currval('tasks_id_seq') n").getLong("n");
        Messages.notify(
            d,
            r,
            "assigned",
            d.cfg("organization").getJSONObject("groups").getString(task.getString("team")),
            "task" + previous);
      }
    }
  }

  static JSONArray inbox(Db d) throws SQLException {
    if (!d.role("approve")) return arr();
    return d.rows(
        """
        select s.record,s.stage,s.voter,a.required,w.version,w.title,w.kind,
          (select count(*) from seats v where v.record=s.record and v.stage=s.stage and v.decision='Approve') votes
        from seats s join approvals a using(record,stage) join work w on w.id=s.record
        where a.status='Pending' and s.decision is null and w.requester<>? and coalesce(w.data->>'implementer','')<>?
          and (s.voter=? or exists(select 1 from delegation g where g.person=s.voter and g.substitute=? and g.starts<=? and g.ends>?))
          and not exists(select 1 from seats used where used.record=s.record and used.stage=s.stage and used.decided_by=?)
        """,
        d.actor,
        d.actor,
        d.actor,
        d.actor,
        d.now,
        d.now,
        d.actor);
  }

  static JSONObject decide(Db d, JSONObject input) throws SQLException {
    String id = need(input, "record"),
        voter = need(input, "voter"),
        choice = need(input, "decision"),
        reason = need(input, "reason");
    var r = Desk.get(d, id, true);
    boolean eligible = false;
    for (Object item : inbox(d)) {
      var s = (JSONObject) item;
      if (s.getString("record").equals(id)
          && s.getString("voter").equals(voter)
          && s.getInt("stage") == input.getInt("stage")) eligible = true;
    }
    allow(eligible);
    if (r.getString("kind").equals("CHG"))
      allow(
          d.role(
              r.getJSONObject("data").optString("type").equals("Emergency")
                  ? "emergency"
                  : "reviewer"));
    check(Set.of("Approve", "Reject", "Return").contains(choice), "Invalid vote");
    var old = Desk.snapshot(r);
    var b = r.getJSONObject("data");
    int stage = b.getInt("stage");
    d.run(
        "update seats set decision=?,reason=?,decided_by=?,decided_at=? where record=? and voter=?"
            + " and stage=?",
        choice,
        reason,
        d.actor,
        d.now,
        id,
        voter,
        stage);
    int n =
        d.one(
                "select count(*) n from seats where record=? and stage=? and decision='Approve'",
                id,
                stage)
            .getInt("n");
    int required =
        d.one("select required from approvals where record=? and stage=?", id, stage)
            .getInt("required");
    var step = b.getJSONObject("plan").getJSONArray("stages").getJSONObject(b.getInt("stepIndex"));
    boolean mandatory = true;
    for (Object who : step.optJSONArray("required", arr())) {
      if (d.one(
              "select 1 from seats where record=? and stage=? and voter=? and decision='Approve'",
              id,
              stage,
              who.toString())
          == null) mandatory = false;
    }
    boolean stop = choice.equals("Return") || n >= required && mandatory;
    if (choice.equals("Reject")) {
      int pending =
          d.one(
                  "select count(*) n from seats where record=? and stage=? and decision is null",
                  id,
                  stage)
              .getInt("n");
      stop =
          !step.optString("reject").equals("impossible")
              || contains(step.optJSONArray("required"), voter)
              || n + pending < required;
    }
    if (stop) {
      d.run(
          "update approvals set status=?,closed=? where record=? and stage=?",
          choice,
          d.now,
          id,
          stage);
      if (choice.equals("Approve")) next(d, r, b.getInt("stepIndex") + 1);
      else {
        b.put("reason", reason);
        r.put(
            "state",
            choice.equals("Reject")
                ? "Rejected"
                : r.getString("kind").equals("CHG") ? "Draft" : "Clarification");
      }
    }
    d.audit(
        id,
        "vote",
        reason,
        obj("seat", voter, "stage", stage, "decision", "Pending"),
        obj("seat", voter, "decision", choice, "delegated", !voter.equals(d.actor)));
    Desk.save(d, r, "decision", reason, old);
    return obj("received", n, "required", required);
  }

  static JSONArray tasks(Db d, boolean late) throws SQLException {
    var result = arr();
    for (Object o :
        d.rows(
            "select t.*,w.state,w.data,w.kind,w.version from tasks t join work w on w.id=t.record"
                + " where t.status not in ('Done','Canceled') and (not ? or t.due<?) order by"
                + " t.due",
            late,
            d.now)) {
      var task = (JSONObject) o;
      if (!d.staff(task.getString("team"), "REQ")) continue;
      var data = (JSONObject) task.remove("data");
      task.put("answers", answers(d, data));
      result.put(task);
    }
    return result;
  }

  static JSONObject answers(Db d, JSONObject data) throws SQLException {
    var a = obj();
    var raw = data.getJSONObject("answers");
    var fields =
        d.one(
                "select definition from catalog where item=? and revision=?",
                data.getString("item"),
                data.getInt("revision"))
            .getJSONObject("definition")
            .getJSONArray("fields");
    for (Object o : fields) {
      var f = (JSONObject) o;
      if (access(d, f, "read")) a.put(f.getString("name"), raw.opt(f.getString("name")));
    }
    return a;
  }

  static JSONObject finishTask(Db d, JSONObject in) throws SQLException {
    String id = need(in, "record");
    var r = Desk.get(d, id, true);
    var t = d.one("select * from tasks where record=? and id=? for update", id, in.getLong("id"));
    allow(t != null && d.staff(t.getString("team"), "REQ"));
    check(
        r.getString("state").equals("In fulfillment")
            && Set.of("Ready", "Failed").contains(t.getString("status")),
        "Blocked task");
    String result = need(in, "status");
    check(Set.of("Done", "Failed", "Reassign").contains(result), "Unknown result");
    String asset = null;
    if (result.equals("Done")) {
      if (t.getBoolean("requires_evidence")) need(in, "evidence");
      if (t.getBoolean("requires_asset")) {
        asset = need(in, "asset");
        var device = Desk.get(d, asset, true);
        allow(Desk.visible(d, device) && device.getString("kind").equals("AST"));
        check(
            device.getString("state").equals("Assigned")
                && device
                    .getJSONObject("data")
                    .optString("custodian")
                    .equals(r.getString("requester")),
            "Assign this device to the requester first");
      }
    } else need(in, "reason");
    String team = result.equals("Reassign") ? need(in, "team") : t.getString("team");
    check(d.cfg("organization").getJSONObject("groups").has(team), "Unknown queue");
    d.run(
        "update tasks set status=?,evidence=?,asset=?,team=?,completed=? where id=?",
        result.equals("Reassign") ? "Ready" : result,
        in.optString("evidence"),
        asset,
        team,
        result.equals("Done") ? d.now : null,
        in.getLong("id"));
    if (result.equals("Done"))
      d.run("update tasks set status='Ready' where prior=? and status='Waiting'", in.getLong("id"));
    d.audit(
        id,
        "task",
        in.optString("reason", result),
        take(t, "id", "team", "status"),
        obj("id", in.getLong("id"), "team", team, "status", result));
    return obj("updated", true);
  }

  static void fulfill(Db d, JSONObject r, JSONObject in) throws SQLException {
    check(r.getString("state").equals("In fulfillment"), "Not ready for fulfillment");
    check(
        d.one(
                "select id from tasks where record=? and mandatory and status not in"
                    + " ('Done','Canceled')",
                r.getString("id"))
            == null,
        "Complete all mandatory tasks");
    var b = r.getJSONObject("data");
    b.put("resolution", need(in, "resolution"));
    if (!b.getJSONObject("sla").has("firstAt"))
      b.getJSONObject("sla").put("firstAt", d.now.toString());
    b.getJSONObject("sla").put("finishAt", d.now.toString());
    r.put("state", "Fulfilled");
  }

  static void closure(Db d, JSONObject r) throws SQLException {
    String id = r.getString("id");
    d.run("update tasks set status='Canceled' where record=? and status<>'Done'", id);
    d.run(
        "update approvals set status='Canceled',closed=? where record=? and status='Pending'",
        d.now,
        id);
    var cfg = d.cfg("survey");
    if (!r.getString("state").equals("Closed")
        || !cfg.optBoolean("enabled")
        || !contains(cfg.getJSONArray("eligible"), r.getString("kind"))) return;
    var due = d.now.plusSeconds(cfg.getLong("delayHours") * 3600);
    d.run(
        "insert into surveys(record,requester,due,expires) values(?,?,?,?) on conflict do nothing",
        id,
        r.getString("requester"),
        due,
        due.plusSeconds(cfg.getLong("expiresDays") * 86400));
    invitations(d);
  }

  static void invitations(Db d) throws SQLException {
    for (Object o :
        d.rows(
            "select * from surveys where due<=? and expires>? and score is null and not reminded"
                + " for update",
            d.now,
            d.now)) {
      var s = (JSONObject) o;
      String id = s.getString("record");
      var r = Desk.get(d, id, false);
      if (!r.getString("state").equals("Closed")) continue;
      if (s.isNull("invited")) {
        Messages.notify(d, r, "survey", s.getString("requester"), "invite");
        d.run("update surveys set invited=? where record=?", d.now, id);
      } else if (!d.now.isBefore(
          time(s.getString("invited"))
              .plusSeconds(d.cfg("survey").getLong("reminderDays") * 86400))) {
        Messages.notify(d, r, "survey", s.getString("requester"), "remind");
        d.run("update surveys set reminded=true where record=?", id);
      }
    }
  }

  // In-flight migrations must revalidate as the requester. Never replay an already delivered task.
  static JSONObject migrateRequest(Db d, JSONObject in) throws SQLException {
    String id = need(in, "record"), reason = need(in, "reason");
    var r = Desk.get(d, id, true);
    allow(d.role("admin") && Desk.staff(d, r) && r.getString("kind").equals("REQ"));
    Desk.version(r, in);
    Desk.enabled(d, "REQ");
    check(
        Set.of("Awaiting approval", "In fulfillment", "Clarification")
            .contains(r.getString("state")),
        "Cannot migrate in this state");
    check(
        d.one("select 1 from tasks where record=? and status in ('Done','Failed')", id) == null,
        "A task has already been attempted");
    check(
        d.one("select 1 from files where record=? and field_key is not null", id) == null,
        "Review protected attachments before migration");
    var old = Desk.snapshot(r);
    var prior = r.getJSONObject("data");
    var actor = d.actor;
    var profile = d.profile;
    var source = d.source;
    try {
      d.assume(r.getString("requester"), "migration");
      init(d, r, obj("item", prior.getString("item"), "answers", prior.get("answers")));
    } finally {
      d.actor = actor;
      d.profile = profile;
      d.source = source;
    }
    var b = r.getJSONObject("data");
    check(
        b.getInt("revision") == in.getInt("revision")
            && prior.getInt("revision") != b.getInt("revision"),
        "Confirm the current published version");
    check(
        b.getJSONObject("answers").similar(prior.getJSONObject("answers")),
        "Migration would discard answers");
    b.put("sla", prior.get("sla")).put("shared", prior.opt("shared"));
    r.put("owner", JSONObject.NULL);
    d.run(
        "update approvals set status='Superseded',closed=? where record=? and status='Pending'",
        d.now,
        id);
    d.run("update tasks set status='Canceled' where record=?", id);
    next(d, r, 0);
    Desk.save(d, r, "migrateWorkflow", reason, old);
    return obj("saved", true);
  }

  static JSONObject handle(Db d, String path, JSONObject in, boolean post) throws SQLException {
    if (!post) {
      if (path.equals("catalog/history")) {
        allow(d.role("admin"));
        return obj("rows", d.rows("select * from catalog order by item,revision desc"));
      }
      if (path.equals("catalog/approvals")) return obj("rows", inbox(d));
      if (path.equals("catalog/tasks")) return obj("rows", tasks(d, in.optBoolean("overdue")));
      var items = arr();
      if (d.cfg("modules").optBoolean("REQ"))
        for (Object x : d.rows("select * from catalog where status='Published' order by item")) {
          var row = (JSONObject) x;
          var def = row.getJSONObject("definition");
          if (!eligible(d, def)) continue;
          var fields = arr();
          for (Object f : def.getJSONArray("fields"))
            if (access(d, (JSONObject) f, "edit")) fields.put(f);
          items.put(
              obj(
                  "item",
                  row.getString("item"),
                  "revision",
                  row.getInt("revision"),
                  "name",
                  def.getString("name"),
                  "hours",
                  def.getInt("hours"),
                  "fields",
                  fields));
        }
      var response = obj("rows", items);
      for (Object item : items)
        for (Object field : ((JSONObject) item).getJSONArray("fields")) {
          var f = (JSONObject) field;
          if (f.optString("type").equals("user") && !response.has("users"))
            response.put(
                "users", d.rows("select id,name from people where active order by name limit 300"));
          if (f.optString("type").equals("asset") && !response.has("assets"))
            response.put(
                "assets",
                d.rows(
                    "select id,title name from work where kind='AST' and data->>'custodian'=?",
                    d.actor));
        }
      return response;
    }
    return switch (path) {
      case "catalog/migrate" -> migrateRequest(d, in);
      case "catalog/publish" -> publish(d, in);
      case "catalog/vote" -> decide(d, in);
      case "catalog/task" -> finishTask(d, in);
      case "catalog/delegate" -> {
        allow(d.role("approve"));
        String delegate = need(in, "substitute");
        d.run(
            "insert into delegation values(?,?,?,?) on conflict(person,substitute) do update set"
                + " starts=excluded.starts,ends=excluded.ends",
            d.actor,
            delegate,
            time(need(in, "starts")),
            time(need(in, "ends")));
        d.audit(
            d.actor,
            "delegate",
            need(in, "reason"),
            null,
            take(in, "substitute", "starts", "ends"));
        yield obj("saved", true);
      }
      case "catalog/rate" -> {
        int score = in.getInt("score");
        String id = need(in, "record");
        allow(
            score >= 1
                && score <= 5
                && d.run(
                        "update surveys set score=?,comment=?,responded=? where record=? and"
                            + " requester=? and score is null and invited is not null and"
                            + " expires>?",
                        score,
                        in.optString("comment"),
                        d.now,
                        id,
                        d.actor,
                        d.now)
                    == 1);
        d.audit(id, "feedback", "Rating recorded", null, null);
        if (score <= 2)
          Messages.notify(
              d, Desk.get(d, id, false), "reminder", d.cfg("survey").getString("followUp"), "low");
        yield obj("saved", true);
      }
      default -> throw new Fault(404, "Unknown catalog operation");
    };
  }
}
