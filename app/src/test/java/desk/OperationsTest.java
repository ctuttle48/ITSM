package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.json.*;
import org.junit.jupiter.api.Test;

class OperationsTest extends Fixture {
  @Test
  void executiveFiltersIntersectBeforeChartsAndStageCounts() throws Exception {
    String asset = server();
    String ci = create(record("CI").put("title", "Mail application"));
    as("alex");
    String high = incident();
    as("tech");
    act("link", "target", asset, "relation", "affects");
    act("link", "target", ci, "relation", "affects");
    String team = read().getString("team");
    act("claim");
    act("start");
    move(10);
    resolve();

    as("alex");
    String low =
        create(
            obj(
                "kind",
                "INC",
                "service",
                "Workplace",
                "title",
                "Headset",
                "impact",
                "Low",
                "urgency",
                "Low",
                "description",
                "No sound"));
    as("tech");
    act("link", "target", ci, "relation", "related");
    act("claim");
    act("start");
    move(10);
    resolve();
    var all = Analytics.executive(d, obj("kind", "INC"));
    var options = all.getJSONObject("options").getJSONObject("INC");
    assertEquals(2, options.getInt("total"));
    assertEquals(2, options.getJSONArray("items").length());
    assertEquals(2, all.getJSONArray("workflows").length());
    assertTrue(contains(options.getJSONArray("teams"), team));

    for (var f :
        List.of(
            obj("ci", ci),
            obj("ci", asset),
            obj("impact", "High"),
            obj("team", team),
            obj("team", team, "impact", "High", "ci", ci))) {
      var filtered = Analytics.executive(d, f.put("kind", "INC"));
      var rows = filtered.getJSONArray("workflows");
      assertEquals(1, rows.length());
      assertEquals(high, rows.getJSONObject(0).getString("id"));
      assertEquals(2, rows.getJSONObject(0).getJSONArray("items").length());
      assertEquals(2, filtered.getJSONObject("options").getJSONObject("INC").getInt("total"));
      var kpis = filtered.getJSONArray("rows");
      assertFalse(kpis.isEmpty());
      assertTrue(kpis.toString().contains(high));
      assertFalse(kpis.toString().contains(low));
      for (Object entry : kpis) assertEquals("INC", ((JSONObject) entry).getString("kind"));
    }
    for (var f : List.of(obj("ci", ci, "impact", "Low"), obj("team", "Other", "ci", asset))) {
      var empty = Analytics.executive(d, f.put("kind", "INC"));
      assertTrue(empty.getJSONArray("workflows").isEmpty());
      assertEquals("No data", empty.getJSONArray("rows").getJSONObject(0).getString("current"));
    }

    // The dashboard cannot reveal links or names outside the reader's CMDB scope.
    d.profile.put("modules", arr("INC"));
    var restricted = Analytics.executive(d, obj("kind", "INC"));
    assertFalse(restricted.toString().contains("Mail application"));
    assertFalse(restricted.toString().contains(asset));
    assertTrue(
        Analytics.executive(d, obj("kind", "INC", "ci", ci)).getJSONArray("workflows").isEmpty());
  }

  @Test
  void executiveChangeRiskAndTeam() throws Exception {
    String asset = server();
    create(change(asset));
    var q = obj("kind", "CHG", "team", "IT", "ci", asset, "risk", "Medium");
    assertEquals(
        id, Analytics.executive(d, q).getJSONArray("workflows").getJSONObject(0).getString("id"));
    assertTrue(Analytics.executive(d, q.put("risk", "High")).getJSONArray("workflows").isEmpty());
  }

  @Test
  void customerMilestonesAndRevocation() throws Exception {
    String inc = incident();
    as("tech");
    act("claim");
    act("start");
    act("note", "text", "Agent notes");
    act(
        "hold",
        "nextReview",
        d.now.plusSeconds(3600).toString(),
        "reason",
        "Waiting",
        "requesterWait",
        true);
    as("alex");
    move(8);
    act("reply", "text", "Ready");
    var flow = read().getJSONArray("stages");
    assertEquals(5, flow.length());
    assertEquals("On hold", flow.getJSONObject(3).getString("state"));
    assertEquals("In progress", flow.getJSONObject(4).getString("state"));
    assertFalse(flow.toString().contains("Agent notes"));
    String asset = server();
    approved(asset);
    String change = id;
    act("link", "target", inc, "relation", "related");
    as("alex");
    assertTrue(Progress.updates(d, null).isEmpty());
    as("tech");
    act("shareProgress", "ticket", inc, "reason", "Customer requests progress");
    assertThrows(Fault.class, () -> act("shareProgress", "ticket", inc, "reason", "Repeat"));
    as("sam");
    assertTrue(Progress.updates(d, null).isEmpty());
    as("alex");
    assertThrows(Fault.class, this::read);
    assertThrows(Fault.class, () -> Progress.calendar(d));
    assertFalse(Progress.updates(d, null).getJSONObject(0).has("window"));
    as("lead");
    act("schedule");
    as("alex");
    id = inc;
    var shown = read().getJSONArray("changes").getJSONObject(0);
    assertEquals(change, shown.getString("id"));
    assertEquals("Scheduled", shown.getString("state"));
    assertTrue(shown.has("window"));
    assertEquals(
        java.util.Set.of("id", "kind", "ticket", "state", "stages", "window"), shown.keySet());
    for (Object row : shown.getJSONArray("stages"))
      assertEquals(java.util.Set.of("at", "state"), ((JSONObject) row).keySet());
    id = change;
    as("tech");
    act("stopProgress", "ticket", inc, "reason", "No longer affected");
    as("alex");
    assertTrue(Progress.updates(d, null).isEmpty());
    assertNotNull(d.one("select 1 from history where action='stopProgress'"));
  }

  @Test
  void calendarControlScope() throws Exception {
    String asset = server();
    create(change(asset));
    act("assess");
    act("route");
    var windows =
        d.cfg("change")
            .append(
                "freezes",
                obj(
                    "name",
                    "Period end",
                    "start",
                    d.now.toString(),
                    "end",
                    d.now.plusSeconds(60).toString()));
    d.run("update settings set value=? where name='change'", windows);
    var agenda = Progress.calendar(d);
    assertEquals(1, agenda.getJSONArray("windows").length());
    var row = agenda.getJSONArray("rows").getJSONObject(0);
    assertEquals("Medium", row.getString("risk"));
    assertEquals("Normal", row.getString("type"));
    assertEquals(1, row.getJSONObject("approval").getInt("required"));
    assertTrue(row.getJSONArray("conflicts").toString().contains("Period end"));
    assertFalse(row.toString().contains("rollback"));
    as("facilities");
    assertTrue(Progress.calendar(d).getJSONArray("rows").isEmpty());
    as("admin");
    assertThrows(Fault.class, () -> Progress.calendar(d));
  }

  JSONObject record(String kind) {
    return obj(
        "kind",
        kind,
        "team",
        "IT",
        "service",
        "Network",
        "title",
        "Test " + kind,
        "type",
        "Server",
        "criticality",
        "High");
  }

  String server() throws Exception {
    as("tech");
    return create(
        record("AST").put("class", "Laptop").put("location", "HQ").put("tag", "SERVER-1"));
  }

  JSONObject change(String asset) {
    return record("CHG")
        .put("type", "Normal")
        .put("asset", asset)
        .put("risk", "Medium")
        .put("impact", "Outage")
        .put("implementer", "tech")
        .put("validator", "reviewer")
        .put("test", "Passed")
        .put("steps", "Upgrade")
        .put("rollback", "Restore image")
        .put("start", d.now.toString())
        .put("end", d.now.plusSeconds(3600).toString())
        .put("success", "Healthy");
  }

  void approved(String asset) throws Exception {
    as("tech");
    create(change(asset));
    act("assess");
    act("route");
    assertThrows(
        Fault.class,
        () ->
            Catalog.decide(
                d,
                obj(
                    "record",
                    id,
                    "voter",
                    "lead",
                    "stage",
                    1,
                    "decision",
                    "Approve",
                    "reason",
                    "Self")));
    as("lead");
    Catalog.decide(
        d,
        obj(
            "record",
            id,
            "voter",
            "lead",
            "stage",
            1,
            "decision",
            "Approve",
            "reason",
            "Reviewed"));
    checkStatus("Approved");
  }

  @Test
  void traceFixToArticle() throws Exception {
    String incident = incident(), asset = server();
    String app = create(record("CI").put("type", "Application"));
    String svc = create(record("CI").put("type", "Business service"));
    id = asset;
    act("link", "relation", "runs on", "target", app);
    id = app;
    act("link", "relation", "supports", "target", svc);
    id = svc;
    act("link", "relation", "related", "target", asset);
    id = incident;
    act("link", "relation", "affects", "target", asset);
    assertTrue(Operations.trace(d, asset).getJSONArray("impact").toString().contains(svc));
    assertTrue(Operations.trace(d, svc).getJSONArray("dependencies").toString().contains(incident));
    String problem =
        create(
            record("PRB").put("impact", "Several people").put("description", "Repeating outage"));
    act("link", "relation", "related", "target", incident);
    act("triage");
    act("investigate");
    act("knownError", "workaround", "Use alternate");
    act(
        "plan",
        "root",
        "Bad update",
        "corrective",
        "Patch",
        "due",
        d.now.plusSeconds(86400).toString());
    approved(asset);
    String approved = id;
    act("schedule");
    as("tech");
    act("implement");
    act("test", "evidence", "Passed");
    assertThrows(Fault.class, () -> act("validate", "evidence", "Self"));
    as("reviewer");
    act("validate", "evidence", "Independent check");
    act("close", "review", "Succeeded");
    id = problem;
    act("verify", "change", approved);
    act("resolve", "evidence", "Stable");
    act("close");
    create(record("KB").put("article", "Install fixed release").put("audience", "All"));
    act("link", "relation", "explains", "target", problem);
    act("review");
    act("publish", "reviewDue", d.now.plusSeconds(86400).toString());
    act("revise", "article", "Unreviewed version", "audience", "All");
    as("alex");
    assertEquals("Install fixed release", data().getString("article"));
    assertFalse(read().toString().contains("Unreviewed"));
  }

  @Test
  void conflictsAndBlackout() throws Exception {
    String a = server();
    approved(a);
    act("schedule");
    String first = id;
    approved(a);
    var cfg = d.cfg("change");
    cfg.append(
        "blackouts",
        obj("name", "Freeze", "start", d.now.toString(), "end", d.now.plusSeconds(60).toString()));
    d.run("update settings set value=? where name='change'", cfg);
    as("tech");
    var ex = assertThrows(Fault.class, () -> act("schedule", "reason", "Bypass"));
    assertTrue(ex.getMessage().contains(first));
    assertTrue(ex.getMessage().contains("Freeze"));
    as("lead");
    act("schedule", "reason", "Approved exception");
    checkStatus("Scheduled");
    act(
        "revise",
        "start",
        d.now.plusSeconds(7200).toString(),
        "end",
        d.now.plusSeconds(10800).toString());
    assertThrows(Fault.class, () -> act("schedule"));
  }

  @Test
  void selfServiceAndCustody() throws Exception {
    incident();
    create(obj("kind", "REQ", "item", "laptop", "answers", obj("delivery", "Pickup")));
    assertEquals(2, Desk.list(d, obj("view", "mine")).getInt("total"));
    assertEquals(1, Desk.list(d, obj("kind", "KB", "q", "VPN")).getInt("total"));
    assertEquals(0, Desk.list(d, obj("kind", "KB", "q", "Internal triage")).getInt("total"));
    String req = id;
    as("manager");
    Catalog.decide(
        d,
        obj(
            "record",
            id,
            "voter",
            "manager",
            "stage",
            1,
            "decision",
            "Approve",
            "reason",
            "Budget"));
    String asset = server();
    act("receive");
    act("stock");
    act("assign", "custodian", "alex");
    assertThrows(Fault.class, () -> act("assign", "custodian", "sam"));
    var task = Catalog.tasks(d, false).getJSONObject(0);
    Catalog.finishTask(
        d, task.put("asset", asset).put("status", "Done").put("evidence", "Collected"));
    id = req;
    act("fulfill", "resolution", "Issued");
  }
}
