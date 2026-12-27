package desk;

import static desk.Db.*;

import jakarta.mail.*;
import jakarta.mail.internet.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Messages {
  static String render(String template, String id, String status) {
    return template.replace("{id}", id).replace("{state}", status);
  }

  static void notify(Db d, JSONObject r, String type, String recipient, String key)
      throws SQLException {
    if (d.source.equals("import")
        || recipient == null
        || recipient.isBlank()
        || d.person(recipient) == null) return;
    String id = r.getString("id");
    var config = d.cfg("notifications");
    String template = config.getJSONObject("templates").optString(type, "");
    if (template.isBlank() || !config.optJSONObject("triggers", obj()).optBoolean(type, true))
      return;
    String event = id + "/" + type + "/" + key;
    String text = render(template, id, r.getString("state"));
    if (type.equals("escalation")) {
      String[] parts = key.split("-");
      text +=
          " "
              + (parts[0].equals("first") ? "First response" : "Completion")
              + " "
              + parts[1]
              + "%.";
    }
    if (d.run(
                "insert into notices(event,recipient,ref,message,created) values(?,?,?,?,?) on"
                    + " conflict do nothing",
                event,
                recipient,
                id,
                text,
                d.now)
            > 0
        && config.optBoolean("email"))
      d.job("mail/" + event + "/" + recipient, "mail", obj("event", event, "to", recipient), d.now);
  }

  static void thresholds(Db d, JSONObject r) throws SQLException {
    var clock = r.getJSONObject("data").optJSONObject("sla");
    if (clock == null) return;
    Clocks.advance(clock, d.now);
    var org = d.cfg("organization");
    String lead =
        org.getJSONObject("groups").optString(r.getString("team"), org.getString("escalate"));
    for (String name : new String[] {"first", "finish"}) {
      if (clock.has(name + "At") || (name.equals("finish") && clock.optBoolean("waiting")))
        continue;
      for (Object threshold : clock.getJSONArray("thresholds")) {
        int percent = ((Number) threshold).intValue();
        if (clock.getLong(name) * 100 < clock.getJSONObject("rule").getLong(name) * 60 * percent)
          continue;
        String key = name + "-" + percent;
        if (clock.optBoolean(key)) continue;
        var target =
            d.cfg("notifications")
                .getJSONObject("targets")
                .optString(String.valueOf(percent), "lead");
        String who =
            switch (target) {
              case "assignee" -> r.optString("owner", lead);
              case "lead" -> lead;
              case "escalate" -> org.getString("escalate");
              default -> target;
            };
        notify(d, r, "escalation", who, key);
        clock.put(key, true);
      }
    }
  }

  // A job can wait across a decision, task reassignment or retry.
  static boolean stillDue(Db d, String id, String event, String recipient) throws SQLException {
    String[] parts = event.split("/");
    if (parts.length < 3) return true;
    String key = parts[2];
    if (key.equals("task") && parts.length == 5) {
      var task =
          d.one(
              "select team from tasks where record=? and id=? and status in ('Ready','Failed')",
              id,
              Long.parseLong(parts[3]));
      return task != null
          && recipient.equals(
              d.cfg("organization").getJSONObject("groups").optString(task.getString("team")));
    }
    if (key.startsWith("timeout"))
      return d.one(
              "select 1 from approvals where record=? and stage=? and status='Pending'",
              id,
              Integer.parseInt(key.substring(7)))
          != null;
    if (key.matches("[0-9]+"))
      return d.one(
              "select 1 from seats s join approvals a using(record,stage) where s.record=? and"
                  + " s.stage=? and s.voter=? and s.decision is null and a.status='Pending'",
              id,
              Integer.parseInt(key),
              recipient)
          != null;
    return true;
  }

  static boolean deliver(Db d, String token, JSONObject payload) throws Exception {
    var row =
        d.one(
            "select n.*,p.email from notices n join people p on p.id=n.recipient where n.event=?"
                + " and n.recipient=? and p.active",
            payload.getString("event"),
            payload.getString("to"));
    if (row == null) return false;
    String event = row.getString("event");
    if (event.startsWith("report/")) {
      var saved = d.one("select * from snapshots where id=?::uuid", row.getString("ref"));
      if (saved == null) return false;
      var original = d.profile;
      String actor = d.actor, source = d.source;
      try {
        d.assume(row.getString("recipient"), "worker");
        Distribution.canDownload(d, saved);
      } finally {
        d.actor = actor;
        d.profile = original;
        d.source = source;
      }
    } else if (event.contains("/reminder/") || event.contains("/approval/")) {
      var record = Desk.get(d, row.getString("ref"), false);
      if (Desk.terminal.contains(record.getString("state")) && !event.endsWith("/low"))
        return false;
      if (!stillDue(d, row.getString("ref"), event, row.getString("recipient"))) return false;
    }
    send(token, row.getString("email"), row.getString("message"));
    return true;
  }

  static String smtp = env("ITSM_SMTP", "127.0.0.1:1025");

  static void send(String token, String to, String message) throws Exception {
    String[] host = smtp.split(":");
    Properties props = new Properties();
    props.setProperty("mail.smtp.host", host[0]);
    props.setProperty("mail.smtp.port", host[1]);
    props.setProperty("mail.smtp.connectiontimeout", "3000");
    props.setProperty("mail.smtp.timeout", "5000");
    var msg =
        new MimeMessage(Session.getInstance(props)) {
          protected void updateMessageID() throws MessagingException {
            setHeader("Message-ID", "<" + hash(token) + "@desk.local>");
          }
        };
    msg.setFrom(new InternetAddress(env("ITSM_FROM", "desk@example.test")));
    msg.setRecipient(Message.RecipientType.TO, new InternetAddress(to, true));
    msg.setSubject("Service center update");
    msg.setText(message, "UTF-8");
    Transport.send(msg);
  }

  static boolean process(Db d) throws SQLException {
    var j =
        d.one(
            "select * from jobs where due<=? and state='waiting' order by due,id limit 1 for update"
                + " skip locked",
            d.now);
    if (j == null) return false;
    int attempt = j.getInt("attempts") + 1;
    var mark = d.conn.setSavepoint();
    try {
      var payload = j.getJSONObject("payload");
      boolean delivered = true;
      switch (j.getString("kind")) {
        case "replay" -> Connectors.replay(d, payload);
        case "report" -> Distribution.generate(d, payload);
        case "mail" -> delivered = deliver(d, j.getString("token"), payload);
        case "tick" -> Desk.tick(d, payload.getString("id"));
        default -> throw new IllegalArgumentException();
      }
      d.run(
          "update jobs set state=?,attempts=?,error=null where id=?",
          delivered ? "sent" : "canceled",
          attempt,
          j.getLong("id"));
    } catch (Exception ex) {
      d.conn.rollback(mark);
      d.run(
          "update jobs set attempts=?,error=?,state=?,due=? where id=?",
          attempt,
          ex.getClass().getSimpleName(),
          attempt >= d.cfg("notifications").getInt("maxAttempts") ? "failed" : "waiting",
          d.now.plusSeconds(60L * attempt),
          j.getLong("id"));
    }
    d.run(
        "insert into deliveries select id,?,attempts,coalesce(error,state) from jobs where id=?",
        d.now,
        j.getLong("id"));
    return true;
  }

  static void schedule(Db d) throws SQLException {
    for (Object x :
        d.rows(
            "select id from work where state not in ('Closed','Canceled','Rejected','Draft') and"
                + " (kind in ('INC','REQ') or kind='CHG' and state='Approval')")) {
      var id = ((JSONObject) x).getString("id");
      d.job("tick/" + id + "/" + (d.now.getEpochSecond() / 60), "tick", obj("id", id), d.now);
    }
    for (Object row :
        d.rows(
            "select * from work where kind='KB' and state='Published' and"
                + " (data->'published'->>'reviewDue')::timestamptz<=? for update",
            d.now)) {
      var article = (JSONObject) row;
      var old = Desk.snapshot(article);
      article.put("state", "Review due");
      Desk.save(d, article, "reviewDue", "Scheduled review", old);
      notify(
          d, article, "reminder", article.getString("owner"), "review" + article.getInt("version"));
    }
    Distribution.schedule(d);
    Catalog.invitations(d);
    d.run("delete from sessions where expires<=?", d.now);
  }
}
