package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import org.json.*;
import org.junit.jupiter.api.Test;

class CatalogTest extends Fixture {
  JSONObject onboard(boolean laptop) {
    return obj(
        "kind",
        "REQ",
        "item",
        "onboarding",
        "answers",
        obj(
            "start",
            "2026-06-01",
            "manager",
            "manager",
            "department",
            "Operations",
            "laptop",
            laptop));
  }

  void vote(String user, String who, int stage) throws Exception {
    as(user);
    Catalog.decide(
        d,
        obj(
            "record",
            id,
            "voter",
            who,
            "stage",
            stage,
            "decision",
            "Approve",
            "reason",
            "Budget checked"));
  }

  void task(String actor) throws Exception {
    as(actor);
    var t = Catalog.tasks(d, false).getJSONObject(0);
    if (actor.equals("facilities")) assertFalse(t.getJSONObject("answers").has("manager"));
    Catalog.finishTask(d, t.put("status", "Done"));
  }

  void publish(JSONObject def) throws Exception {
    as("admin");
    Catalog.publish(
        d,
        obj(
            "item",
            "onboarding",
            "revision",
            1,
            "mode",
            "publish",
            "reason",
            "Team update",
            "definition",
            def));
  }

  @Test
  void laptopEligibility() throws Exception {
    var input = obj("kind", "REQ", "item", "laptop", "answers", obj("delivery", "Ship"));
    assertThrows(Fault.class, () -> create(input));
    input.getJSONObject("answers").put("address", "Fictional depot");
    create(input);
    checkStatus("Awaiting approval");
    input.put("answers", obj("delivery", "Pickup"));
    create(input);
    as("sam");
    assertThrows(Fault.class, () -> create(input));
  }

  @Test
  void approvalPrivacyAndQuorum() throws Exception {
    var def = Catalog.definition(d, "onboarding").getJSONObject("definition");
    def.append(
        "stages", obj("voters", arr("vote1", "vote2", "vote3", "vote4", "vote5"), "percent", 50));
    publish(def);
    as("alex");
    incident();
    create(onboard(true));
    as("tech");
    act("note", "text", "Restricted details");
    as("manager");
    assertThrows(Fault.class, this::read);
    for (Object x : Desk.list(d, obj()).getJSONArray("rows"))
      assertEquals("KB", ((org.json.JSONObject) x).getString("kind"));
    assertFalse(Catalog.inbox(d).toString().contains("answers"));
    Catalog.handle(
        d,
        "catalog/delegate",
        obj(
            "substitute",
            "delegate",
            "starts",
            d.now.minusSeconds(10).toString(),
            "ends",
            d.now.plusSeconds(300).toString(),
            "reason",
            "Away"),
        true);
    move(6);
    as("delegate");
    assertEquals(0, Catalog.inbox(d).length());
    move(-6);
    vote("delegate", "manager", 1);
    assertThrows(Fault.class, () -> vote("manager", "manager", 1));
    vote("vote1", "vote1", 2);
    vote("vote2", "vote2", 2);
    assertEquals(0, count("tasks"));
    vote("vote3", "vote3", 2);
    assertEquals(3, count("tasks"));
    var audit = d.one("select * from history where action='vote' order by seq limit 1");
    assertEquals("delegate", audit.getString("actor"));
    assertEquals("manager", audit.getJSONObject("following").getString("seat"));
  }

  @Test
  void pinnedOnboarding() throws Exception {
    var def = Catalog.definition(d, "onboarding").getJSONObject("definition");
    def.getJSONArray("tasks").getJSONObject(0).put("name", "Revised");
    publish(def);
    as("alex");
    create(onboard(false));
    vote("manager", "manager", 1);
    as("alex");
    def.getJSONArray("tasks").getJSONObject(0).put("name", "Third");
    as("admin");
    Catalog.publish(
        d,
        obj(
            "item",
            "onboarding",
            "revision",
            2,
            "mode",
            "publish",
            "reason",
            "New tasks",
            "definition",
            def));
    as("tech");
    assertEquals(2, data().getInt("revision"));
    assertEquals("Revised", Catalog.tasks(d, false).getJSONObject(0).getString("title"));
    task("tech");
    assertThrows(Fault.class, () -> act("fulfill", "resolution", "Too soon"));
    task("facilities");
    as("tech");
    act("fulfill", "resolution", "Account and badge ready");
    as("alex");
    act("confirm");
    checkStatus("Closed");
    create(onboard(false));
    assertEquals(3, data().getInt("revision"));
    as("manager");
    Catalog.decide(
        d,
        obj("record", id, "voter", "manager", "stage", 1, "decision", "Reject", "reason", "Wait"));
    assertEquals(2, count("tasks"));
  }

  @Test
  void explicitMigration() throws Exception {
    var def = Catalog.definition(d, "onboarding").getJSONObject("definition");
    create(onboard(false));
    vote("manager", "manager", 1);
    as("alex");
    var request = read();
    String due = request.getJSONObject("data").getJSONObject("sla").getString("finishDue");
    def.getJSONArray("tasks").getJSONObject(0).put("name", "New instructions");
    publish(def);
    var change =
        obj(
            "record",
            id,
            "revision",
            2,
            "version",
            request.getInt("version"),
            "reason",
            "Apply reviewed steps");
    assertThrows(Fault.class, () -> Catalog.migrateRequest(d, change));
    as("tech");
    assertThrows(Fault.class, () -> Catalog.migrateRequest(d, change));
    d.profile.append("roles", "admin");
    Catalog.migrateRequest(d, change);
    checkStatus("Awaiting approval");
    assertTrue(Catalog.tasks(d, false).isEmpty());
    assertEquals(due, data().getJSONObject("sla").getString("finishDue"));
    assertEquals(2, data().getInt("revision"));
    var event = d.one("select * from history where action='migrateWorkflow'");
    assertEquals("Apply reviewed steps", event.getString("reason"));
    assertEquals("tech", event.getString("actor"));
    assertEquals(1, event.getJSONObject("previous").getJSONObject("fields").getInt("revision"));
    vote("manager", "manager", 2);
    as("tech");
    assertEquals("New instructions", Catalog.tasks(d, false).getJSONObject(0).getString("title"));
    task("tech");
    d.profile.append("roles", "admin");
    change.put("version", read().getInt("version"));
    assertThrows(Fault.class, () -> Catalog.migrateRequest(d, change));
    task("facilities");
    as("tech");
    act("fulfill", "resolution", "Revised process complete");
    checkStatus("Fulfilled");
    assertTrue(data().getJSONObject("sla").has("firstAt"));
  }

  @Test
  void quorumAfterMinorityRejection() throws Exception {
    var def = Catalog.definition(d, "onboarding").getJSONObject("definition");
    def.put(
        "stages",
        arr(
            obj(
                "voters",
                arr("vote1", "vote2", "vote3"),
                "percent",
                50,
                "reject",
                "impossible",
                "timeoutHours",
                4,
                "reminderHours",
                2)));
    publish(def);
    as("alex");
    create(onboard(false));
    move(121);
    Desk.tick(d, id);
    assertEquals(
        3, d.one("select count(*) n from notices where event like '%/reminder/%'").getInt("n"));
    as("vote1");
    Catalog.decide(
        d,
        obj("record", id, "stage", 1, "voter", "vote1", "decision", "Reject", "reason", "Concern"));
    move(120);
    Desk.tick(d, id);
    as("alex");
    checkStatus("Awaiting approval");
    assertEquals(
        1, d.one("select count(*) n from notices where event like '%/timeout1'").getInt("n"));
    vote("vote2", "vote2", 1);
    vote("vote3", "vote3", 1);
    as("alex");
    checkStatus("In fulfillment");
    assertFalse(Messages.stillDue(d, id, id + "/reminder/1/2", "vote2"));
    move(2410);
    Desk.tick(d, id);
    Desk.tick(d, id);
    assertEquals(
        2,
        d.one("select count(*) n from notices where event like '%/reminder/task/%'").getInt("n"));
    var key =
        d.one("select event from notices where recipient='tech' and event like '%/reminder/task/%'")
            .getString("event");
    assertTrue(Messages.stillDue(d, id, key, "tech"));
    task("tech");
    assertFalse(Messages.stillDue(d, id, key, "tech"));
  }

  @Test
  void feedbackCohort() throws Exception {
    incident();
    as("tech");
    act("claim");
    act("start");
    resolve();
    as("alex");
    act("confirm");
    var rate = obj("record", id, "score", 5);
    Catalog.handle(d, "catalog/rate", rate, true);
    assertThrows(Fault.class, () -> Catalog.handle(d, "catalog/rate", rate, true));
    create(onboard(false));
    vote("manager", "manager", 1);
    task("facilities");
    task("tech");
    act("fulfill", "resolution", "Done");
    as("alex");
    act("confirm");
    Catalog.invitations(d);
    assertEquals(2, count("surveys"));
    as("tech");
    var scores = Reports.summary(d, obj()).getJSONArray("feedback");
    assertEquals(2, scores.length());
    for (Object o : scores) {
      var row = (JSONObject) o;
      assertEquals(1, row.getInt("invites"));
      if (row.getString("kind").equals("INC")) assertEquals(100, row.getInt("satisfied"));
      else assertTrue(row.isNull("satisfied"));
    }
  }
}
