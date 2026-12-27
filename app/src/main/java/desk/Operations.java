package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Operations {
  static final Set<String> kinds = Set.of("CHG", "AST", "CI", "PRB", "KB");

  static void init(Db d, JSONObject r, JSONObject in) throws SQLException {
    String kind = r.getString("kind"), team = need(in, "team");
    allow(kinds.contains(kind) && d.staff(team, kind));
    r.put("team", team)
        .put("owner", d.actor)
        .put("title", need(in, "title"))
        .put("service", need(in, "service"));
    JSONObject b = r.getJSONObject("data");
    switch (kind) {
      case "AST", "CI" -> {
        allow(d.role("custodian"));
        b =
            take(
                in,
                "tag",
                "serial",
                "model",
                "vendor",
                "class",
                "location",
                "cost",
                "purchased",
                "warranty",
                "renewal",
                "seats",
                "type",
                "criticality");
        need(b, "criticality");
        need(b, "type");
        if (kind.equals("AST")) {
          need(b, "tag");
          need(b, "class");
          need(b, "location");
          check(
              b.optDouble("cost", 0) >= 0 && b.optInt("seats", 0) >= 0,
              "Invalid cost or seat count");
          r.put("state", "Ordered");
        } else r.put("state", "Active");
      }
      case "PRB" -> {
        b.put("impact", need(in, "impact")).put("description", need(in, "description"));
      }
      case "KB" -> {
        r.put("state", "Draft");
        b.put("revision", 1)
            .put("audience", need(in, "audience"))
            .put("article", need(in, "article"))
            .put("tags", in.optString("tags"));
        if (in.has("fromRecord")) {
          var source = Desk.get(d, need(in, "fromRecord"), false);
          allow(Desk.staff(d, source));
          check(
              source.getJSONObject("data").has("resolution") && in.optBoolean("redacted"),
              "Review and remove sensitive information first");
          b.put("source", source.getString("id"));
        }
      }
      case "CHG" -> {
        r.put("state", "Draft");
        b =
            take(
                in,
                "type",
                "template",
                "asset",
                "risk",
                "impact",
                "implementer",
                "validator",
                "start",
                "end",
                "test",
                "steps",
                "rollback",
                "success",
                "justification");
        validateChange(d, b);
      }
    }
    r.put("data", b);
  }

  static void validateChange(Db d, JSONObject b) throws SQLException {
    for (String f :
        List.of(
            "type",
            "asset",
            "risk",
            "impact",
            "implementer",
            "validator",
            "start",
            "end",
            "test",
            "steps",
            "rollback",
            "success")) need(b, f);
    check(Set.of("Standard", "Normal", "Emergency").contains(b.getString("type")), "Unknown type");
    check(Set.of("Low", "Medium", "High").contains(b.getString("risk")), "Unknown risk");
    check(time(b.getString("start")).isBefore(time(b.getString("end"))), "Invalid window");
    var asset = Desk.get(d, b.getString("asset"), false);
    allow(Desk.visible(d, asset) && Set.of("AST", "CI").contains(asset.getString("kind")));
    if (b.getString("type").equals("Emergency")) need(b, "justification");
    for (String user : List.of("implementer", "validator"))
      check(d.person(b.getString(user)) != null, "Unknown " + user);
  }

  static void state(String current, String... allowed) {
    check(List.of(allowed).contains(current), "Action not allowed in this state");
  }

  static void act(Db d, JSONObject r, JSONObject in, String action) throws SQLException {
    String kind = r.getString("kind"), s = r.getString("state"), id = r.getString("id");
    var b = r.getJSONObject("data");
    switch (kind) {
      case "AST" -> asset(d, r, in, action);
      case "CI" -> {
        allow(d.role("custodian") && action.equals("retire") && s.equals("Active"));
        r.put("state", "Retired");
      }
      case "PRB" -> {
        switch (action) {
          case "triage" -> {
            state(s, "New");
            r.put("state", "Triage");
          }
          case "investigate" -> {
            state(s, "Triage");
            r.put("state", "Investigation");
          }
          case "knownError" -> {
            state(s, "Investigation", "Fix planned");
            b.put("workaround", need(in, "workaround")).put("known", true);
          }
          case "plan" -> {
            state(s, "Investigation");
            b.put("root", need(in, "root"))
                .put("corrective", need(in, "corrective"))
                .put("due", need(in, "due"));
            time(b.getString("due"));
            r.put("state", "Fix planned");
          }
          case "verify" -> {
            state(s, "Fix planned");
            var change = Desk.get(d, need(in, "change"), false);
            allow(Desk.visible(d, change) && change.getString("kind").equals("CHG"));
            check(
                change.getString("state").equals("Closed")
                    && change.getJSONObject("data").optBoolean("passed"),
                "Verify a successful closed change");
            d.run(
                "insert into edges values(?,?,'fixes',?) on conflict do nothing",
                change.getString("id"),
                id,
                d.now);
            r.put("state", "Verification");
          }
          case "resolve" -> {
            state(s, "Verification");
            b.put("effectiveness", need(in, "evidence"));
            r.put("state", "Resolved");
          }
          case "close" -> {
            state(s, "Resolved");
            r.put("state", "Closed");
          }
          case "reopen" -> {
            state(s, "Closed", "Resolved");
            r.put("state", "Investigation");
          }
          default -> throw new Fault(422, "Invalid problem action");
        }
      }
      case "KB" -> {
        switch (action) {
          case "review" -> {
            state(s, "Draft", "Review due");
            r.put("state", "In review");
          }
          case "return" -> {
            allow(d.role("publisher"));
            state(s, "In review");
            b.put("comments", need(in, "reason"));
            r.put("state", "Draft");
          }
          case "publish" -> {
            allow(d.role("publisher"));
            state(s, "In review");
            check(time(need(in, "reviewDue")).isAfter(d.now), "Choose a future review date");
            var published =
                take(b, "revision", "article", "audience", "tags")
                    .put("title", r.getString("title"))
                    .put("publishedAt", d.now.toString())
                    .put("reviewDue", in.getString("reviewDue"))
                    .put("approvedBy", d.actor);
            b.put("published", published);
            d.run(
                "insert into revisions values(?,?,?,?,?)",
                id,
                b.getInt("revision"),
                published,
                d.actor,
                d.now);
            r.put("state", "Published");
          }
          case "revise", "rollbackArticle" -> {
            state(s, "Published", "Review due", "Draft");
            var source = in;
            if (action.equals("rollbackArticle")) {
              var row =
                  d.one(
                      "select content from revisions where id=? and revision=?",
                      id,
                      in.getInt("revision"));
              check(row != null, "No published revision");
              source = row.getJSONObject("content");
            }
            b.put("revision", b.getInt("revision") + 1)
                .put("article", need(source, "article"))
                .put("audience", need(source, "audience"));
            r.put("state", "Draft");
          }
          case "retire" -> {
            allow(d.role("publisher"));
            r.put("state", "Retired");
          }
          default -> throw new Fault(422, "Invalid knowledge action");
        }
      }
      case "CHG" -> change(d, r, in, action);
      default -> throw new Fault(422, "Invalid action");
    }
  }

  static void asset(Db d, JSONObject r, JSONObject in, String action) throws SQLException {
    allow(d.role("custodian"));
    var b = r.getJSONObject("data");
    String s = r.getString("state"), id = r.getString("id");
    switch (action) {
      case "receive" -> {
        state(s, "Ordered");
        r.put("state", "Received");
      }
      case "stock" -> {
        state(s, "Received", "Returned", "Repair");
        r.put("state", "In stock");
      }
      case "assign", "move" -> {
        if (action.equals("move")) {
          state(s, "Assigned");
          need(in, "reason");
          d.run("update custody set ended=? where asset=? and ended is null", d.now, id);
        } else state(s, "In stock");
        String person = need(in, "custodian");
        check(
            d.person(person) != null && d.person(person).getBoolean("active"), "Invalid custodian");
        d.run("insert into custody(asset,holder,assigned) values(?,?,?)", id, person, d.now);
        b.put("custodian", person).put("returnDue", in.optString("returnDue"));
        r.put("state", "Assigned");
      }
      case "returnAsset", "lost", "stolen" -> {
        state(s, "Assigned");
        b.remove("custodian");
        d.run("update custody set ended=? where asset=? and ended is null", d.now, id);
        r.put(
            "state",
            action.equals("returnAsset") ? "Returned" : action.equals("lost") ? "Lost" : "Stolen");
      }
      case "repair" -> {
        state(s, "Returned", "In stock");
        r.put("state", "Repair");
      }
      case "retire" -> {
        state(s, "Returned", "In stock", "Repair", "Lost", "Stolen");
        r.put("state", "Retirement");
        b.put("retiredBy", d.actor);
      }
      case "dispose" -> {
        state(s, "Retirement");
        allow(!d.actor.equals(b.getString("retiredBy")) && d.role("approve"));
        b.put("evidence", need(in, "evidence")).put("disposalApprovedBy", d.actor);
        r.put("state", "Disposed");
      }
      case "allocate" -> {
        check(
            !s.equals("Disposed")
                && d.one("select count(*) n from licenses where asset=?", id).getInt("n")
                    < b.optInt("seats"),
            "No available seats");
        d.run("insert into licenses values(?,?,?)", id, need(in, "holder"), d.now);
      }
      case "release" ->
          check(
              d.run("delete from licenses where asset=? and holder=?", id, need(in, "holder")) > 0,
              "No allocation");
      default -> throw new Fault(422, "Invalid asset action");
    }
  }

  static Set<String> impact(Db d, String id, boolean reverse, boolean restrict)
      throws SQLException {
    Set<String> seen = new LinkedHashSet<>();
    var queue = new ArrayDeque<String>();
    queue.add(id);
    while (!queue.isEmpty()) {
      String key = queue.remove();
      if (seen.contains(key)) continue;
      if (restrict && !Desk.visible(d, Desk.get(d, key, false))) continue;
      seen.add(key);
      for (Object x : d.rows("select src,dst,relation from edges where src=? or dst=?", key, key)) {
        var link = (JSONObject) x;
        boolean outgoing = key.equals(link.getString("src"));
        boolean forward = !link.getString("relation").equals("depends on");
        if ((reverse ? !forward : forward) == outgoing)
          queue.add(outgoing ? link.getString("dst") : link.getString("src"));
      }
    }
    return seen;
  }

  static JSONObject trace(Db d, String id) throws SQLException {
    allow(Desk.staff(d, Desk.get(d, id, false)));
    var result = obj();
    for (boolean reverse : new boolean[] {true, false}) {
      var out = arr();
      for (String key : impact(d, id, reverse, true))
        if (!key.equals(id))
          out.put(take(Desk.get(d, key, false), "id", "title", "service", "owner", "state"));
      result.put(reverse ? "dependencies" : "impact", out);
    }
    return result;
  }

  static boolean overlaps(Instant from, Instant to, JSONObject other) {
    return from.isBefore(time(other.getString("end")))
        && to.isAfter(time(other.getString("start")));
  }

  static JSONArray conflicts(Db d, JSONObject r) throws SQLException {
    var b = r.getJSONObject("data");
    var cfg = d.cfg("change");
    var start = time(b.getString("start"));
    var end = time(b.getString("end"));
    var found = arr();
    boolean fits = cfg.getJSONArray("maintenance").isEmpty();
    for (Object x : cfg.getJSONArray("maintenance")) {
      var w = (JSONObject) x;
      if (!start.isBefore(time(w.getString("start"))) && !end.isAfter(time(w.getString("end"))))
        fits = true;
    }
    if (!fits) found.put("Outside maintenance window");
    for (String k : List.of("blackouts", "freezes"))
      for (Object x : cfg.getJSONArray(k)) {
        var w = (JSONObject) x;
        if (overlaps(start, end, w)
            && w.optString("service", r.getString("service")).equals(r.getString("service")))
          found.put(w.getString("name"));
      }
    var impacted = impact(d, b.getString("asset"), false, false);
    for (Object x :
        d.rows(
            "select * from work where kind='CHG' and state in"
                + " ('Scheduled','Implementing','Validation') and id<>?",
            r.getString("id"))) {
      var other = (JSONObject) x;
      var fields = other.getJSONObject("data");
      if (overlaps(start, end, fields)
          && (other.getString("service").equals(r.getString("service"))
              || !Collections.disjoint(
                  impacted, impact(d, fields.getString("asset"), false, false))))
        found.put(
            Desk.visible(d, other)
                ? other.getString("id") + " · " + other.getString("service")
                : "Restricted change");
    }
    return found;
  }

  static void change(Db d, JSONObject r, JSONObject in, String action) throws SQLException {
    var b = r.getJSONObject("data");
    var cfg = d.cfg("change");
    String state = r.getString("state"), type = b.getString("type");
    switch (action) {
      case "assess" -> {
        state(state, "Draft");
        r.put("state", "Assessment");
      }
      case "route" -> {
        state(state, "Assessment");
        if (type.equals("Standard")) {
          var template = cfg.getJSONObject("templates").getJSONObject(need(b, "template"));
          check(
              template.optBoolean("active")
                  && template.getString("group").equals(r.getString("team"))
                  && template.getString("risk").equals(b.getString("risk"))
                  && Duration.between(time(b.getString("start")), time(b.getString("end")))
                          .toSeconds()
                      <= template.getLong("maxHours") * 3600,
              "Template limits exceeded");
          b.put("templateVersion", template.getInt("version"));
          r.put("state", "Approved");
        } else {
          var stage =
              type.equals("Emergency")
                  ? obj("voters", arr(cfg.getString("emergency")))
                  : obj(
                      "voters",
                      cfg.getJSONArray("reviewers"),
                      "percent",
                      b.getString("risk").equals("High") ? 100 : cfg.getInt("percent"));
          b.put("plan", obj("stages", arr(stage)));
          Catalog.next(d, r, 0);
        }
      }
      case "revise" -> {
        state(state, "Draft", "Assessment", "Approval", "Scheduled", "Approved");
        for (String k :
            List.of(
                "start",
                "end",
                "asset",
                "risk",
                "impact",
                "steps",
                "test",
                "validator",
                "implementer",
                "rollback",
                "success")) if (in.has(k)) b.put(k, need(in, k));
        validateChange(d, b);
        String asset = b.getString("asset");
        d.run(
            "delete from edges where src=? and relation='affects' and dst<>?",
            r.getString("id"),
            asset);
        d.run(
            "insert into edges values(?,?,'affects',?) on conflict do nothing",
            r.getString("id"),
            asset,
            d.now);
        d.run(
            "update approvals set status='Superseded',closed=? where record=? and status='Pending'",
            d.now,
            r.getString("id"));
        b.remove("approvedAt");
        b.remove("exception");
        r.put("state", "Assessment");
      }
      case "schedule" -> {
        state(state, "Approved");
        d.one("select pg_advisory_xact_lock(512900)");
        var conflicts = conflicts(d, r);
        if (!conflicts.isEmpty() && cfg.optBoolean("block")) {
          check(d.role("exception") && !in.optString("reason").isBlank(), "Conflict: " + conflicts);
          b.put("exception", in.getString("reason"));
        }
        b.put("scheduled", d.now.toString()).put("conflicts", conflicts);
        r.put("state", "Scheduled");
      }
      case "implement" -> {
        state(state, "Scheduled");
        allow(d.actor.equals(b.getString("implementer")));
        r.put("state", "Implementing");
        b.put("actualStart", d.now.toString());
      }
      case "test" -> {
        state(state, "Implementing");
        b.put("result", need(in, "evidence"));
        r.put("state", "Validation");
      }
      case "validate" -> {
        state(state, "Validation");
        allow(
            d.actor.equals(b.getString("validator"))
                && !d.actor.equals(b.getString("implementer")));
        b.put("validation", need(in, "evidence"))
            .put("passed", true)
            .put("actualEnd", d.now.toString());
        r.put("state", "Review");
      }
      case "fail" -> {
        state(state, "Implementing", "Validation");
        b.put("failure", need(in, "reason")).put("passed", false);
        r.put("state", "Failed");
      }
      case "rollback" -> {
        state(state, "Failed");
        b.put("rollbackEvidence", need(in, "evidence")).put("actualEnd", d.now.toString());
        r.put("state", "Review");
      }
      case "close" -> {
        state(state, "Review");
        b.put("retrospective", need(in, "review"));
        r.put("state", "Closed");
      }
      case "cancelChange" -> {
        state(state, "Draft", "Assessment", "Approval", "Approved", "Scheduled");
        need(in, "reason");
        r.put("state", "Canceled");
      }
      default -> throw new Fault(422, "Invalid change action");
    }
  }

  static void knowledge(Db d, JSONObject r, JSONObject in) throws SQLException {
    allow(
        r.getString("kind").equals("KB")
            && r.getJSONObject("data").has("published")
            && !r.getString("state").equals("Retired"));
    d.run(
        "insert into ratings values(?,?,?) on conflict(id,actor) do update set"
            + " helpful=excluded.helpful",
        r.getString("id"),
        d.actor,
        in.getBoolean("helpful"));
    d.audit(r.getString("id"), "helpful", "Article feedback", null, take(in, "helpful"));
  }

  static JSONArray calendar(Db d) throws SQLException {
    var rows = arr();
    for (Object x :
        d.rows("select * from work where kind='CHG' order by (data->>'start')::timestamptz")) {
      var r = (JSONObject) x;
      if (!Desk.staff(d, r)) continue;
      var b = r.getJSONObject("data");
      var row =
          take(r, "id", "title", "state", "service", "owner", "team", "version")
              .put("window", take(b, "start", "end", "asset"))
              .put("risk", b.get("risk"))
              .put("type", b.get("type"))
              .put("exception", b.has("exception"))
              .put(
                  "outcome",
                  b.has("rollbackEvidence")
                      ? "Rolled back"
                      : b.optBoolean("passed") ? "Validated" : "");
      if (r.getString("state").equals("Approval"))
        row.put("approval", Progress.approval(d, r.getString("id")));
      row.put("conflicts", Desk.terminal.contains(r.getString("state")) ? arr() : conflicts(d, r));
      rows.put(row);
    }
    return rows;
  }
}
