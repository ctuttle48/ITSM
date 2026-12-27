package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import org.json.*;
import org.junit.jupiter.api.Test;

class PolicyTest extends Fixture {
  @Test
  void overnightAndDaylightSaving() throws Exception {
    var cal = obj("zone", "America/Chicago", "days", arr(6), "opens", "22:00", "closes", "05:00");
    Instant start = Instant.parse("2026-03-08T04:00:00Z"),
        end = Instant.parse("2026-03-08T10:00:00Z");
    assertEquals(21600, Clocks.shift(cal, start, end, 0));
    assertEquals(end.getEpochSecond(), Clocks.shift(cal, start, null, 21600));
    assertEquals(
        28800,
        Clocks.shift(
            cal, Instant.parse("2026-11-01T03:00:00Z"), Instant.parse("2026-11-01T11:00:00Z"), 0));
  }

  @Test
  void delayedInvitationAndClockResume() throws Exception {
    d.run("update settings set value=value||'{\"delayHours\":24}' where name='survey'");
    incident();
    as("tech");
    act("claim");
    act("start");
    move(5);
    act("reply", "text", "Investigating");
    act("priority", "priority", "P1", "reason", "Expanded impact");
    assertEquals(
        "P2",
        data()
            .getJSONObject("sla")
            .getJSONArray("adjustments")
            .getJSONObject(0)
            .getJSONObject("rule")
            .getString("priority"));
    move(5);
    resolve();
    as("alex");
    act("confirm");
    move(60);
    act("reopen", "reason", "Recurrence");
    assertEquals(0, count("surveys"));
    move(5);
    as("tech");
    assertEquals(900, data().getJSONObject("sla").getLong("finish"));
    resolve();
    as("alex");
    act("confirm");
    move(1441);
    Catalog.invitations(d);
    assertTrue(read().getBoolean("survey"));
  }

  @Test
  void reportRestrictions() throws Exception {
    incident();
    assertThrows(Fault.class, () -> Distribution.api(d, "reports/customer", obj()));
    d.run("update settings set value=value||'{\"customers\":true}' where name='reporting'");
    as("sam");
    var brief = (JSONObject) Distribution.api(d, "reports/customer", obj());
    assertEquals(0, brief.getInt("total"));
    assertThrows(Fault.class, () -> Distribution.api(d, "reports/drill", obj("ids", arr(id))));
    as("alex");
    brief = (JSONObject) Distribution.api(d, "reports/customer", obj());
    assertEquals(1, brief.getInt("total"));
    assertFalse(brief.has("rows"));
  }

  @Test
  void restrictedCatalogAttachment() throws Exception {
    var def = Catalog.definition(d, "laptop").getJSONObject("definition");
    def.append(
        "fields",
        obj(
            "name",
            "file",
            "label",
            "Approval letter",
            "type",
            "attachment",
            "read",
            arr("Facilities")));
    as("admin");
    Catalog.publish(
        d,
        obj(
            "mode",
            "publish",
            "definition",
            def,
            "item",
            "laptop",
            "revision",
            1,
            "reason",
            "Test"));
    as("alex");
    create(
        obj(
            "kind",
            "REQ",
            "item",
            "laptop",
            "answers",
            obj("delivery", "Pickup", "file", obj("name", "memo.txt", "content", "VGVzdA=="))));
    assertEquals(1, read().getJSONArray("replies").length());
    as("tech");
    assertFalse(Desk.canReadFile(d, read(), "file"));
    assertEquals(0, read().getJSONArray("replies").length());
  }

  @Test
  void adminLockAndDraft() throws Exception {
    create(obj("kind", "REQ", "item", "laptop", "answers", obj(), "draft", true));
    checkStatus("Draft");
    assertFalse(data().has("sla"));
    act("submit", "answers", obj("delivery", "Pickup"));
    checkStatus("Awaiting approval");
    assertTrue(data().has("sla"));
    as("admin");
    var p = d.person("admin").put("active", false).put("reason", "Test");
    assertThrows(Fault.class, () -> Admin.handle(d, "admin/account", p, true));
  }

  @Test
  void failedEventReplay() throws Exception {
    Connectors.monitor = random();
    d.run(
        "update settings set"
            + " value=value||'{\"monitoring\":true,\"mapping\":{\"training\":{\"service\":\"Unknown\"}}}'"
            + " where name='connectors'");
    var event =
        obj("event", "test", "source", "training", "title", "Lost link", "severity", "critical");
    assertEquals(
        "failed",
        Connectors.receive(d, "monitoring", Connectors.monitor, event).getString("outcome"));
    d.run("update settings set value=value||'{\"mapping\":{}}' where name='connectors'");
    as("admin");
    var payload = obj("channel", "monitoring", "event", "test");
    Connectors.replay(d, payload);
    assertThrows(Fault.class, () -> Connectors.replay(d, payload));
    assertEquals(1, d.one("select count(*) n from work where kind='INC'").getInt("n"));
  }
}
