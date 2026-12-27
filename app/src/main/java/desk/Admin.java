package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class Admin {
  static final Set<String> training =
      Set.of(
          "alex",
          "sam",
          "tech",
          "lead",
          "facilities",
          "manager",
          "delegate",
          "admin",
          "vote1",
          "vote2",
          "vote3",
          "vote4",
          "vote5",
          "reviewer");
  static final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(11);

  static void seed(Db d) throws SQLException {
    d.one("select pg_advisory_xact_lock(414045)");
    if (d.one("select id from people limit 1") != null) {
      seedKnowledge(d);
      return;
    }
    if (!demo) {
      String pw = env("ITSM_ADMIN_PASSWORD", "");
      check(pw.length() >= 16, "Set ITSM_ADMIN_PASSWORD");
      d.run(
          "insert into people(id,name,email,password_hash,profile)"
              + " values('admin','Administrator','admin@example.test',?,?)",
          encoder.encode(pw),
          obj("roles", arr("admin", "audit"), "groups", arr()));
      return;
    }
    for (String id :
        "alex sam tech lead facilities manager delegate admin vote1 vote2 vote3 vote4 vote5 reviewer"
            .split(" ")) {
      var roles = arr("requester");
      var groups = arr();
      switch (id) {
        case "tech", "lead", "reviewer" -> {
          roles =
              arr("requester", "agent", "reports", "custodian", "publisher", "reviewer", "approve");
          groups = arr("Desk", "Infrastructure", "IT");
          if (id.equals("lead")) {
            roles.put("exception");
            roles.put("audit");
            roles.put("emergency");
            roles.put("data");
            roles.put("onBehalf");
          }
        }
        case "facilities" -> {
          roles = arr("agent", "reports");
          groups = arr("Facilities");
        }
        case "admin" -> roles = arr("admin", "audit");
        case "alex", "sam" -> {}
        default -> roles.put("approve");
      }
      var p =
          obj(
              "roles",
              roles,
              "groups",
              groups,
              "modules",
              arr("INC", "REQ", "CHG", "PRB", "KB", "AST", "CI"),
              "department",
              id.equals("sam") ? "Technology" : "Operations",
              "location",
              "HQ",
              "manager",
              "manager");
      d.run(
          "insert into people(id,name,email,profile) values(?,?,?,?)",
          id,
          Character.toUpperCase(id.charAt(0)) + id.substring(1),
          id + "@example.test",
          p);
    }
    seedKnowledge(d);
  }

  static void seedKnowledge(Db d) throws SQLException {
    if (!demo
        || d.run(
                "insert into settings(name,value) values('sampleArticles','{}') on conflict do"
                    + " nothing")
            == 0) return;
    try (var stream = Admin.class.getResourceAsStream("/articles.sql");
        var stmt = d.conn.createStatement()) {
      stmt.execute(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    } catch (java.io.IOException ex) {
      throw new SQLException(ex);
    }
  }

  static JSONObject session(Db d, String actor) throws SQLException {
    d.assume(actor, "session");
    String token = random();
    d.run(
        "insert into sessions values(?,?,?)",
        hash(token),
        actor,
        d.now.plusSeconds(60L * d.cfg("organization").getLong("timeoutMinutes")));
    d.audit(actor, "sign-in", "Session opened", null, null);
    return obj(
        "token",
        token,
        "id",
        actor,
        "home",
        d.role("admin")
            ? "admin"
            : d.role("agent") ? "list" : d.role("approve") ? "queue" : "home");
  }

  static JSONObject login(Db d, JSONObject body) throws Exception {
    String id = need(body, "id");
    var user = d.one("select * from people where id=? and active", id);
    if (user == null) throw new Fault(401, "Sign-in failed");
    if (!(demo
        && training.contains(id)
        && body.optBoolean("demo")
        && user.getString("email").endsWith("@example.test"))) {
      if (user.isNull("password_hash")
          || !encoder.matches(body.optString("password"), user.getString("password_hash")))
        throw new Fault(401, "Sign-in failed");
    }
    Identity.otp(d, id, body.optString("otp"));
    return session(d, id);
  }

  static void auth(Db d, String token) throws SQLException {
    var s = d.one("select actor from sessions where token=? and expires>?", hash(token), d.now);
    if (s == null) throw new Fault(401, "Sign in to continue");
    d.assume(s.getString("actor"), "api");
  }

  static JSONObject me(Db d) throws SQLException {
    var o =
        obj(
            "id",
            d.actor,
            "profile",
            d.profile,
            "org",
            d.cfg("organization"),
            "modules",
            d.cfg("modules"),
            "notices",
            d.rows(
                "select id,ref,message,created from notices where recipient=? order by id desc"
                    + " limit 30",
                d.actor));
    o.put("customer", d.cfg("reporting").optBoolean("customers"));
    if (d.role("agent") || d.role("admin"))
      o.put("people", d.rows("select id,name from people where active order by id"));
    return o;
  }

  static JSONObject handle(Db d, String path, JSONObject values, boolean post) throws Exception {
    if (path.equals("audit")) {
      allow(d.role("audit"));
      return obj(
          "rows",
          d.rows(
              """
              select * from history where actor like ? and object_id ilike ? and action ilike ?
              and at>=? and at<? order by seq desc limit 200
              """,
              "%" + values.optString("actor") + "%",
              "%" + values.optString("object") + "%",
              "%" + values.optString("action") + "%",
              time(values.optString("from", "1970-01-01T00:00:00Z")),
              time(values.optString("to", "2999-01-01T00:00:00Z"))));
    }
    allow(d.role("admin"));
    if (!post)
      return obj(
          "health",
          d.rows("select * from heartbeats"),
          "delivery",
          d.rows(
              "select d.*,j.kind,j.payload->>'to' recipient from deliveries d join jobs j on"
                  + " j.id=d.job order by d.at desc limit 80"),
          "events",
          d.rows("select * from connectors order by at desc limit 100"),
          "backups",
          d.rows("select * from backup_log order by at desc limit 10"),
          "settings",
          d.rows("select * from settings order by name"),
          "people",
          d.rows("select id,name,email,active,profile,revision from people order by id"),
          "jobs",
          d.rows("select id,kind,state,attempts,due,error from jobs order by id desc limit 100"));
    if (path.equals("admin/test")) return Connectors.probe(d, need(values, "channel"));
    if (path.equals("admin/replay")) {
      Connectors.replay(d, values);
      d.audit(need(values, "event"), "replay", need(values, "reason"), null, null);
      return obj("replayed", true);
    }
    if (path.equals("admin/dependencies")) {
      return obj(
          "open",
          d.rows(
              "select kind,count(*) n from work where state not in ('Closed','Canceled','Rejected')"
                  + " group by kind"),
          "reports",
          d.rows("select name,definition->>'kind' kind from report_defs where not paused"),
          "workflows",
          d.rows(
              "select item,revision,definition->'tasks' tasks from catalog where"
                  + " status='Published'"));
    }
    if (path.equals("admin/preview")) {
      if (values.has("template"))
        return obj("text", Messages.render(need(values, "template"), "INC-000001", "Assigned"));
      return Clocks.policy(d.cfg("sla"), values);
    }
    String reason = need(values, "reason");
    if (path.equals("admin/retry")) {
      check(
          d.run(
                  "update jobs set state='waiting',due=?,attempts=0 where id=? and state='failed'",
                  d.now,
                  values.getLong("id"))
              == 1,
          "Job is not failed");
      d.audit("job/" + values.getLong("id"), "retry", reason, null, null);
      return obj("queued", true);
    }
    if (path.equals("admin/account")) {
      String id = need(values, "id");
      d.one("select pg_advisory_xact_lock(414045)");
      var old = d.person(id);
      var profile = values.getJSONObject("profile");
      String password = values.optString("password");
      if (!password.isBlank())
        check(password.length() >= 14 && password.length() <= 64, "Use 14 to 64 characters");
      if (old != null && values.optInt("revision") != old.getInt("revision"))
        throw new Fault(409, "Reload account");
      d.run(
          """
          insert into people(id,name,email,active,profile,password_hash) values(?,?,?,?,?,?)
          on conflict(id) do update set name=excluded.name,email=excluded.email,active=excluded.active,
          profile=excluded.profile,revision=people.revision+1,password_hash=coalesce(excluded.password_hash,people.password_hash)
          """,
          id,
          need(values, "name"),
          need(values, "email"),
          values.getBoolean("active"),
          profile,
          password.isBlank() ? null : encoder.encode(password));
      check(
          d.one(
                  "select id from people where active and profile->'roles' @> '[\"admin\"]' and"
                      + " (password_hash is not null or ?) limit 1",
                  demo)
              != null,
          "Keep an active administrator");
      d.run("delete from sessions where actor=?", id);
      d.audit(id, "access", reason, old, d.person(id));
      return obj("saved", true);
    }
    String key = need(values, "name");
    var v = values.getJSONObject("value");
    var old = d.cfg(key);
    if (key.equals("retention")) {
      for (String name : old.getJSONObject("days").keySet())
        check(v.getJSONObject("days").getInt(name) > 0, "Retention days must be positive");
      if (v.getBoolean("policyApproved")) allow(d.role("retention"));
    }
    if (key.equals("connectors") && v.optBoolean("entra")) Identity.test();
    if (key.equals("notifications")) {
      check(
          v.getInt("maxAttempts") > 0
              && v.getInt("maxAttempts") <= 20
              && v.getInt("reminderHours") > 0,
          "Invalid notification limits");
      v.getJSONObject("triggers");
      v.getJSONObject("targets");
      v.getJSONObject("templates");
    }
    if (key.equals("modules")) {
      for (String k : old.keySet()) v.getBoolean(k);
    }
    if (key.equals("sla")) {
      var rules = v.getJSONArray("rules");
      check(
          Clocks.matches(rules.getJSONObject(rules.length() - 1), obj()),
          "Last SLA rule must be a fallback");
      for (Object rule : rules) {
        var c = Clocks.policy(v, (JSONObject) rule);
        Clocks.start(c, d.now);
      }
    }
    if (key.equals("organization")) {
      check(v.getString("theme").matches("#[A-Fa-f0-9]{6}"), "Use a six-digit color");
      for (String field : List.of("logo", "favicon"))
        if (v.has(field))
          check(
              v.getString(field).length() < 500000
                  && v.getString(field).matches("data:image/(png|jpeg);base64,[a-zA-Z0-9+/=]+"),
              "Use a small PNG or JPEG file");
      need(v, "name");
      v.getJSONObject("groups");
      v.getJSONArray("services");
      v.getJSONArray("locations");
      check(v.getLong("autoCloseHours") > 0 && v.getLong("reopenDays") >= 0, "Invalid time window");
      ZoneId.of(v.getString("zone"));
      check(
          v.getInt("timeoutMinutes") > 0 && v.getInt("fileKB") > 0 && v.getInt("fileKB") <= 4096,
          "Invalid limits");
    }
    if (d.run(
            "update settings set value=?,version=version+1 where name=? and version=?",
            v,
            key,
            values.getInt("version"))
        != 1) throw new Fault(409, "Reload configuration");
    d.audit(key, "configure", reason, old, v);
    return obj("saved", true);
  }
}
