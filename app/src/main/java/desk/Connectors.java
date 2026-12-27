package desk;

import static desk.Db.*;
import static java.nio.charset.StandardCharsets.UTF_8;

import java.security.MessageDigest;
import java.sql.*;
import org.json.*;

class Connectors {
  static String monitor = env("ITSM_MONITOR_KEY", ""), mail = env("ITSM_INBOUND_KEY", "");

  static JSONObject probe(Db d, String name) throws Exception {
    String result =
        switch (name) {
          case "entra" -> {
            Identity.test();
            yield "Issuer and signing key discovery succeeded";
          }
          case "rest" -> {
            Desk.list(d, obj("size", "1"));
            yield "Record query succeeded";
          }
          case "monitoring", "inbound" -> {
            String key = name.equals("inbound") ? mail : monitor;
            check(key.length() >= 24, "Set the connector key first");
            var point = d.conn.setSavepoint();
            String actor = d.actor, source = d.source;
            var profile = d.profile;
            try {
              var synthetic =
                  obj(
                      "event",
                      random(),
                      "sender",
                      "alex@example.test",
                      "subject",
                      "Test",
                      "text",
                      "Synthetic",
                      "verified",
                      true,
                      "title",
                      "Probe",
                      "source",
                      "synthetic",
                      "severity",
                      "warning");
              String status = accept(d, name, key, synthetic).getString("outcome");
              yield "Synthetic event " + status + ". Test rolled back.";
            } finally {
              d.conn.rollback(point);
              d.actor = actor;
              d.profile = profile;
              d.source = source;
            }
          }
          default -> throw new Fault(422, "Unknown connector");
        };
    d.audit(name, "connectorTest", result, null, null);
    return obj("result", result);
  }

  static JSONObject receive(Db d, String channel, String key, JSONObject in) throws SQLException {
    String secret = channel.equals("monitoring") ? monitor : mail;
    allow(
        secret.length() >= 24
            && d.cfg("connectors").optBoolean(channel)
            && MessageDigest.isEqual(secret.getBytes(UTF_8), key.getBytes(UTF_8)));
    String event = need(in, "event");
    var sp = d.conn.setSavepoint();
    try {
      return accept(d, channel, key, in);
    } catch (SQLException | Fault | org.json.JSONException e) {
      d.conn.rollback(sp);
      d.run(
          "insert into connectors(channel,event,actor,at,outcome) values(?,?,'system',?,'failed')"
              + " on conflict do nothing",
          channel,
          event,
          d.now);
      d.run("insert into inbox_failures values(?,?,?) on conflict do nothing", channel, event, in);
      if (e instanceof java.sql.SQLTransientException)
        d.job(
            "retry/" + channel + "/" + hash(event),
            "replay",
            obj("event", event, "channel", channel),
            d.now.plusSeconds(60));
      d.audit(channel, "integration", "Event failed", null, obj("event", event));
      return obj("outcome", "failed");
    }
  }

  static void replay(Db d, JSONObject in) throws SQLException {
    String channel = need(in, "channel"), event = need(in, "event");
    var row =
        d.one(
            "select * from inbox_failures join connectors using(channel,event) where channel=? and"
                + " event=? and outcome='failed' for update",
            channel,
            event);
    check(row != null, "No failed event available");
    String actor = d.actor, source = d.source;
    var profile = d.profile;
    d.run("delete from inbox_failures where channel=? and event=?", channel, event);
    d.run("delete from connectors where channel=? and event=?", channel, event);
    try {
      accept(
          d, channel, channel.equals("monitoring") ? monitor : mail, row.getJSONObject("payload"));
      d.run(
          "update connectors set attempts=? where channel=? and event=?",
          row.getInt("attempts") + 1,
          channel,
          event);
    } finally {
      d.actor = actor;
      d.profile = profile;
      d.source = source;
    }
  }

  static JSONObject accept(Db d, String channel, String key, JSONObject in) throws SQLException {
    var cfg = d.cfg("connectors");
    String secret = channel.equals("monitoring") ? monitor : mail;
    allow(
        secret.length() >= 24
            && cfg.optBoolean(channel)
            && MessageDigest.isEqual(secret.getBytes(UTF_8), key.getBytes(UTF_8)));
    String event = need(in, "event");
    d.one("select pg_advisory_xact_lock(hashtext(?))", channel + event);
    var prior = d.one("select * from connectors where channel=? and event=?", channel, event);
    if (prior != null)
      return obj(
          "duplicate",
          true,
          "outcome",
          prior.getString("outcome"),
          "id",
          prior.optString("record"));
    String id = null, outcome = "accepted";
    if (channel.equals("monitoring")) {
      d.assume(cfg.getString("serviceUser"), "monitoring");
      Desk.enabled(d, "INC");
      String source = need(in, "source");
      var mapping = cfg.getJSONObject("mapping").optJSONObject(source, obj());
      String service = mapping.optString("service", in.optString("service", "Network"));
      String severity = need(in, "severity");
      boolean recovery = severity.equals("recovery");
      d.one("select pg_advisory_xact_lock(hashtext(?))", source);
      var existing =
          d.one(
              "select * from work where kind='INC' and data->>'source'=? and state not in"
                  + " ('Canceled','Closed') order by created desc limit 1 for update",
              source);
      if (existing == null && recovery) outcome = "quarantined";
      else if (existing == null) {
        String level =
            severity.equals("critical") ? "High" : severity.equals("warning") ? "Medium" : "Low";
        id =
            Desk.create(
                d,
                obj(
                    "kind",
                    "INC",
                    "title",
                    need(in, "title"),
                    "description",
                    "Monitoring event",
                    "service",
                    service,
                    "impact",
                    level,
                    "urgency",
                    level),
                "monitor:" + hash(event));
        d.run("update work set data=data||?::jsonb where id=?", obj("source", source), id);
        if (mapping.has("ci")) {
          var ci = Desk.get(d, mapping.getString("ci"), false);
          allow(Desk.visible(d, ci));
          d.run("insert into edges values(?,?,'affects',?)", id, ci.getString("id"), d.now);
        }
      } else {
        id = existing.getString("id");
        allow(Desk.visible(d, existing));
        Desk.reply(
            d,
            existing,
            obj(
                "text",
                recovery
                    ? "Recovery alert. Validate service before closing."
                    : "Repeated alert received."),
            false);
        Messages.notify(
            d,
            existing,
            "reply",
            existing.optString("owner", d.cfg("organization").getString("escalate")),
            event);
      }
    } else {
      var sender = d.one("select id from people where email=? and active", need(in, "sender"));
      if (in.optBoolean("automatic")) outcome = "suppressed";
      else if (!in.optBoolean("verified") || sender == null) outcome = "quarantined";
      else {
        d.assume(sender.getString("id"), "inbound");
        Desk.enabled(d, "INC");
        if (in.has("replyTo")) {
          var parent =
              d.one(
                  "select w.* from connectors c join work w on w.id=c.record where"
                      + " c.channel='inbound' and c.event=? and c.outcome='accepted' for update",
                  need(in, "replyTo"));
          if (parent == null
              || !Desk.visible(d, parent)
              || Desk.terminal.contains(parent.optString("state"))) outcome = "quarantined";
          else {
            id = parent.getString("id");
            Desk.act(
                d,
                id,
                obj(
                    "action",
                    "reply",
                    "text",
                    need(in, "text"),
                    "version",
                    parent.getInt("version")));
          }
        } else
          id =
              Desk.create(
                  d,
                  obj(
                      "kind",
                      "INC",
                      "title",
                      need(in, "subject"),
                      "description",
                      need(in, "text"),
                      "impact",
                      "Low",
                      "urgency",
                      "Medium",
                      "service",
                      "Workplace"),
                  "mail:" + hash(event));
      }
    }
    d.run(
        "insert into connectors(channel,event,actor,at,outcome,record) values(?,?,?,?,?,?)",
        channel,
        event,
        d.actor,
        d.now,
        outcome,
        id);
    d.audit(
        id == null ? channel : id,
        "integration",
        outcome,
        null,
        obj("channel", channel, "event", event));
    return obj("outcome", outcome, "id", id);
  }
}
