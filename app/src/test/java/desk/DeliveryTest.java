package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import com.icegreen.greenmail.util.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;
import org.junit.jupiter.api.*;

class DeliveryTest extends Fixture {
  @Test
  void reportOnlyTeamsAndChicagoMonths() throws Exception {
    d.now = Instant.parse("2026-03-01T05:59:00Z");
    String id = incident();
    var feb = obj("month", "2026-02", "kind", "INC");
    var mar = obj("month", "2026-03", "kind", "INC");
    assertThrows(Fault.class, () -> Reports.summary(d, feb));
    as("admin");
    var row = Desk.get(d, id, false);
    d.profile.put("roles", arr("reports")).put("modules", arr("INC"));
    assertTrue(Reports.summary(d, feb).getJSONArray("states").isEmpty());
    d.profile.put("reportTeams", arr(row.getString("team")));
    assertFalse(Desk.staff(d, row));
    assertFalse(Desk.visible(d, row));
    assertEquals(1, Reports.summary(d, feb).getJSONArray("states").length());
    assertTrue(Reports.summary(d, mar).getJSONArray("states").isEmpty());
    assertEquals(1, Analytics.executive(d, feb).getJSONArray("workflows").length());
    assertFalse(Analytics.metrics(d, feb).isEmpty());
    assertEquals(Instant.parse("2026-04-01T05:00:00Z"), Reports.window(d, mar).end());
    d.profile.put("modules", arr("KB"));
    assertTrue(Reports.summary(d, feb).getJSONArray("states").isEmpty());
  }

  @Test
  void workflowCohortsAndMonthlyLine() throws Exception {
    d.now = Instant.parse("2026-03-01T04:30:00Z");
    incident();
    d.now = Instant.parse("2026-03-01T06:30:00Z");
    incident();
    var q = obj("month", "2026-03", "kind", "INC");
    assertThrows(Fault.class, () -> Analytics.executive(d, q));
    as("tech");
    assertEquals(1, Analytics.executive(d, q).getJSONArray("workflows").length());
    assertEquals(
        2, Analytics.executive(d, q.put("period", "quarter")).getJSONArray("workflows").length());
    var opts = obj("kind", "INC", "group", "month", "chart", "Line");
    var result = (JSONObject) Distribution.api(d, "reports/preview", opts);
    assertEquals(1, result.getJSONObject("groups").getInt("2026-02"));
    assertEquals(1, result.getJSONObject("groups").getInt("2026-03"));
    assertThrows(
        Fault.class, () -> Distribution.api(d, "reports/preview", opts.put("group", "team")));
    as("facilities");
    assertTrue(Analytics.executive(d, q).getJSONArray("workflows").isEmpty());
  }

  @Test
  void retentionRespectsHolds() throws Exception {
    d.now = Instant.parse("2025-11-05T16:00:00Z");
    String held = incident();
    act("reply", "text", "Hold this", "file", obj("name", "one.txt", "content", "VGVzdA=="));
    incident();
    act("reply", "text", "Expire this", "file", obj("name", "two.txt", "content", "VGVzdA=="));
    as("lead");
    Data.api(d, "data/hold", obj("id", held, "hold", true, "reason", "Pending review"));
    d.now = Instant.parse("2026-01-01T18:00:00Z");
    Distribution.api(
        d,
        "reports/save",
        obj(
            "name",
            "Q4",
            "frequency",
            "quarterly",
            "zone",
            "America/Chicago",
            "day",
            1,
            "time",
            "08:00",
            "recipients",
            arr("tech"),
            "kind",
            "INC"));
    Distribution.schedule(d);
    Distribution.generate(
        d, d.one("select payload from jobs where kind='report'").getJSONObject("payload"));
    assertEquals(1, count("snapshots"));
    move(366 * 1440);
    as("admin");
    var policy =
        obj(
            "name",
            "retention",
            "version",
            1,
            "reason",
            "Authorized synthetic test",
            "value",
            d.cfg("retention").put("policyApproved", true));
    assertThrows(Fault.class, () -> Admin.handle(d, "admin", policy, true));
    d.profile.append("roles", "retention");
    Admin.handle(d, "admin", policy, true);
    var preview = Data.retention(d, obj());
    for (Object value : preview.getJSONArray("rows")) {
      var row = (JSONObject) value;
      if (Set.of("reports", "attachments").contains(row.getString("class")))
        assertEquals(1, row.getInt("held"));
    }
    var run =
        obj(
            "class",
            "attachments",
            "version",
            preview.getInt("version"),
            "apply",
            true,
            "count",
            2,
            "reason",
            "Training test");
    assertThrows(Fault.class, () -> Data.retention(d, run));
    assertEquals(2, count("files"));
    // Exercise the database failure path without altering the migration or another schema.
    var beforeGuard = d.conn.setSavepoint();
    d.run("create table test_guard (file_id uuid references files(id))");
    d.run("insert into test_guard select id from files");
    assertTrue(Data.retention(d, run.put("count", 1)).getBoolean("failed"));
    assertEquals(2, count("files"));
    assertNotNull(d.one("select seq from history where action='executeFailed'"));
    d.conn.rollback(beforeGuard);
    Data.retention(d, run);
    assertEquals(1, count("files"));
    assertEquals(held, d.one("select record from files").getString("record"));
    assertThrows(Fault.class, () -> Data.retention(d, run.put("class", "reports")));
    assertEquals(1, count("snapshots"));
    assertNotNull(d.one("select seq from history where action='execute'"));
  }

  @Test
  void scopedCustomAggregations() throws Exception {
    d.now = Instant.parse("2025-11-05T16:00:00Z");
    for (int i = 1; i <= 2; i++) {
      as("alex");
      incident();
      as("tech");
      act("claim");
      act("start");
      move(10 * i);
      resolve();
    }
    d.now = Instant.parse("2026-01-01T18:00:00Z");
    as("alex");
    incident();
    as("lead");
    var def =
        obj(
            "frequency",
            "quarterly",
            "zone",
            "America/Chicago",
            "kind",
            "INC",
            "group",
            "service",
            "aggregate",
            "Mean completion minutes",
            "output",
            "Summary",
            "chart",
            "Bars");
    var r = (JSONObject) Distribution.api(d, "reports/preview", def);
    assertEquals(2, r.getInt("total"));
    assertEquals(15, r.getJSONObject("groups").getDouble("Network"));
    var csv = new String((byte[]) Distribution.api(d, "reports/csv", def));
    assertTrue(csv.contains("Mean completion minutes"));
    assertFalse(csv.contains("INC-"));
    def.put("aggregate", "Distinct owners");
    r = (JSONObject) Distribution.api(d, "reports/preview", def);
    assertEquals(1, r.getJSONObject("groups").getInt("Network"));
    as("facilities");
    for (String measure : List.of("Distinct owners", "Mean completion minutes", "Records")) {
      var empty =
          (JSONObject) Distribution.api(d, "reports/preview", def.put("aggregate", measure));
      assertTrue(empty.getJSONObject("groups").isEmpty());
    }
    def.put("aggregate", "Other");
    assertThrows(Fault.class, () -> Distribution.api(d, "reports/preview", def));
  }

  @Test
  void annualKpis() throws Exception {
    for (int i = 1; i <= 12; i++) {
      d.now = LocalDate.of(2025, i, 15).atTime(15, 0).toInstant(ZoneOffset.UTC);
      as("alex");
      incident();
      as("tech");
      act("claim");
      act("start");
      move(10);
      act("reply", "text", "On it");
      move(i == 12 ? 280 : 30);
      resolve();
    }
    var stats = Analytics.executive(d, obj("month", "2025-12")).getJSONArray("rows");
    var high = stats.getJSONObject(0);
    var low = stats.getJSONObject(2);
    assertEquals("Target met", high.getString("status"));
    assertEquals("Below minimum", low.getString("status"));
    assertEquals(290, low.getInt("current"));
    assertEquals("Target met", low.getJSONArray("months").getJSONObject(10).getString("status"));
    for (Object month : high.getJSONArray("months")) {
      var rows = ((JSONObject) month).getJSONArray("members");
      assertEquals(1, rows.length());
      assertTrue(Desk.visible(d, Desk.get(d, rows.getJSONObject(0).getString("id"), false)));
    }
    assertFalse(Analytics.metrics(d, obj()).isEmpty());
  }

  @Test
  void quarterlyRetryAndRevocation() throws Exception {
    d.now = Instant.parse("2025-11-05T13:00:00Z");
    incident();
    d.now = Instant.parse("2026-01-01T18:00:00Z");
    as("lead");
    Distribution.api(
        d,
        "reports/save",
        obj(
            "name",
            "Q4",
            "frequency",
            "quarterly",
            "zone",
            "America/Chicago",
            "day",
            1,
            "time",
            "08:00",
            "recipients",
            arr("tech"),
            "kind",
            "INC"));
    Distribution.schedule(d);
    Distribution.schedule(d);
    assertEquals(1, d.one("select count(*) n from jobs where kind='report'").getInt("n"));
    var p = d.one("select payload from jobs where kind='report'").getJSONObject("payload");
    assertEquals("2025-10-01T05:00:00Z", p.getString("start"));
    assertEquals("2026-01-01T06:00:00Z", p.getString("end"));
    Distribution.generate(d, p);
    Distribution.generate(d, p);
    assertEquals(1, count("snapshots"));
    assertEquals(1, d.one("select count(*) n from jobs where token like 'delivery/%'").getInt("n"));
    var key = d.one("select id from snapshots").getString("id");
    assertThrows(Fault.class, () -> Distribution.download(d, key));
    as("tech");
    assertTrue(new String(Distribution.download(d, key)).contains(id));
    d.run("update people set profile=profile||'{\"groups\":[]}' where id='tech'");
    as("tech");
    assertThrows(Fault.class, () -> Distribution.download(d, key));
  }

  @Test
  void migrationAndHold() throws Exception {
    as("lead");
    String header = "external_id,kind,title,service,type,team,criticality,related\r\n";
    String good = "a,CI,=Finance,Network,Server,IT,High,\r\n";
    var input = obj("csv", header + good + "a,CI,Second,Network,Host,IT,Low,\r\n");
    int records = count("work");
    assertEquals(1, Data.ingest(d, input).getJSONArray("errors").length());
    assertEquals(records, count("work"));
    input
        .put("csv", header + good + "b,CI,Application,Network,App,IT,Low,a\r\n")
        .put("apply", true);
    assertTrue(Data.ingest(d, input).getBoolean("applied"));
    assertEquals(records + 2, count("work"));
    assertEquals(1, count("edges"));
    assertEquals(0, count("notices"));
    String csv = new String((byte[]) Data.api(d, "data/export", obj("kind", "CI")));
    assertTrue(csv.contains("'=Finance"));
    assertTrue(csv.contains("Application"));
    as("admin");
    assertEquals(6, Data.retention(d, obj()).getJSONArray("rows").length());
    assertThrows(
        Fault.class, () -> Data.retention(d, obj("apply", true, "reason", "Unauthorized")));
  }

  @Test
  void mailRetry() throws Exception {
    String previous = Messages.smtp;
    var server = new GreenMail(new ServerSetup(0, "127.0.0.1", "smtp"));
    try {
      as("admin");
      var cfg = d.cfg("notifications");
      cfg.getJSONObject("templates").put("opened", "Check {id}");
      Admin.handle(
          d,
          "admin",
          obj("name", "notifications", "version", 1, "value", cfg, "reason", "Template revision"),
          true);
      assertEquals(
          "Check INC-000001",
          Admin.handle(d, "admin/preview", obj("template", "Check {id}"), true).getString("text"));
      as("alex");
      incident();
      as("tech");
      act("note", "text", "Confidential note");
      Messages.smtp = "127.0.0.1:1";
      Messages.process(d);
      assertEquals(1, d.one("select attempts from jobs order by id limit 1").getInt("attempts"));
      server.start();
      Messages.smtp = "127.0.0.1:" + server.getSmtp().getPort();
      move(2);
      Messages.process(d);
      Messages.process(d);
      assertTrue(server.waitForIncomingEmail(3000, 1));
      assertEquals(1, server.getReceivedMessages().length);
      var msg = server.getReceivedMessages()[0];
      assertEquals("alex@example.test", msg.getAllRecipients()[0].toString());
      assertTrue(msg.getContent().toString().contains("Check " + id));
      assertFalse(msg.getContent().toString().contains("Confidential"));
      assertEquals(2, d.one("select attempts from jobs order by id limit 1").getInt("attempts"));
      as("alex");
      create(obj("kind", "REQ", "item", "laptop", "answers", obj("delivery", "Pickup")));
      move(1441);
      Desk.tick(d, id);
      Desk.tick(d, id);
      assertEquals(
          1, d.one("select count(*) n from notices where event like '%/reminder/%'").getInt("n"));
    } finally {
      server.stop();
      Messages.smtp = previous;
    }
  }

  @Test
  void moduleSwitch() throws Exception {
    incident();
    act("reply", "text", "Read me", "file", obj("name", "one.txt", "content", "VGVzdA=="));
    var snapshot = data().getJSONObject("sla");
    as("admin");
    var modules = d.cfg("modules");
    Admin.handle(
        d,
        "admin",
        obj("name", "modules", "version", 1, "value", modules.put("INC", false), "reason", "Pause"),
        true);
    as("alex");
    assertThrows(Fault.class, this::incident);
    as("admin");
    Admin.handle(
        d,
        "admin",
        obj("name", "modules", "version", 2, "value", modules.put("INC", true), "reason", "Resume"),
        true);
    as("alex");
    assertTrue(snapshot.similar(data().getJSONObject("sla")));
    assertEquals(1, count("files"));
  }
}
