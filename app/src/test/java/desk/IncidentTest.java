package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.sql.SQLException;
import java.util.*;
import org.junit.jupiter.api.*;

class IncidentTest extends Fixture {
  @Test
  void outageThroughClosure() throws Exception {
    incident();
    as("tech");
    act("claim");
    act("start");
    move(5);
    act("reply", "text", "Investigating");
    move(8);
    resolve();
    as("alex");
    act("confirm");
    checkStatus("Closed");
    assertEquals(300, data().getJSONObject("sla").getInt("first"));
    assertEquals(780, data().getJSONObject("sla").getInt("finish"));
    as("lead");
    var stats = Reports.summary(d, obj());
    assertEquals(
        id, stats.getJSONArray("states").getJSONObject(0).getJSONArray("ids").getString(0));
    assertEquals(100, stats.getJSONObject("finish").getInt("rate"));
  }

  @Test
  void holidayFriday() throws Exception {
    var cfg = d.cfg("sla");
    cfg.getJSONObject("calendars").getJSONObject("Office").append("holidays", "2026-05-25");
    d.run("update settings set value=? where name='sla'", cfg);
    incident();
    as("tech");
    act("note", "text", "internal");
    var clock = data().getJSONObject("sla");
    assertEquals("2026-05-26T13:15:00Z", clock.getString("firstDue"));
    assertFalse(clock.has("firstAt"));
  }

  @Test
  void privateAccessAndAudit() throws Exception {
    incident();
    as("tech");
    act("claim");
    act("note", "text", "agent only");
    act("transfer", "reason", "shift", "team", "Desk", "owner", "lead");
    var entry = d.one("select * from history where action='transfer'");
    assertEquals("tech", entry.getJSONObject("previous").getString("owner"));
    assertEquals("lead", entry.getJSONObject("following").getString("owner"));
    assertEquals("shift", entry.getString("reason"));
    assertEquals(d.now, time(entry.getString("at")));
    as("alex");
    assertTrue(read().getJSONArray("replies").isEmpty());
    as("sam");
    assertThrows(Fault.class, this::read);
    for (Object x : Desk.list(d, obj()).getJSONArray("rows"))
      assertEquals("KB", ((org.json.JSONObject) x).getString("kind"));
    as("admin");
    assertThrows(Fault.class, this::read);
    Admin.handle(
        d,
        "admin",
        obj(
            "name",
            "sla",
            "version",
            1,
            "reason",
            "review",
            "value",
            d.cfg("sla").put("thresholds", arr(80, 90, 100))),
        true);
    assertEquals(
        "admin", d.one("select actor from history where action='configure'").getString("actor"));
    assertThrows(SQLException.class, () -> d.run("delete from history"));
  }

  @Test
  void thresholdsOnce() throws Exception {
    var cfg =
        d.cfg("sla").put("rules", arr(obj("calendar", "Always", "first", 100, "finish", 100)));
    d.run("update settings set value=? where name='sla'", cfg);
    incident();
    as("tech");
    act("claim");
    act("start");
    act("reply", "text", "Investigating");
    move(50);
    act(
        "hold",
        "requesterWait",
        true,
        "reason",
        "Need details",
        "nextReview",
        d.now.plusSeconds(7200).toString());
    move(60);
    Desk.tick(d, id);
    as("alex");
    act("reply", "text", "Details");
    move(25);
    for (int n : new int[] {1, 2, 3}) {
      Desk.tick(d, id);
      Desk.tick(d, id);
      assertEquals(
          n, d.one("select count(*) n from notices where event like '%escalation%'").getInt("n"));
      move(n == 1 ? 15 : 10);
    }
    assertEquals(3600, data().getJSONObject("sla").getInt("paused"));
  }

  @Test
  void majorReview() throws Exception {
    incident();
    as("tech");
    act("claim");
    act("start");
    act(
        "major",
        "lead",
        "lead",
        "communications",
        "tech",
        "deadline",
        d.now.plusSeconds(1800).toString());
    act("draftUpdate", "text", "Repair underway");
    assertThrows(Fault.class, () -> act("approveUpdate"));
    as("lead");
    act("approveUpdate");
    assertThrows(Fault.class, this::resolve);
    act(
        "resolve",
        "resolution",
        "Repaired",
        "code",
        "Fixed",
        "actionOwner",
        "tech",
        "review",
        "Replace unit",
        "due",
        d.now.plusSeconds(3600).toString());
    assertEquals("tech", data().getJSONObject("review").getString("owner"));
    as("alex");
    assertEquals("Repair underway", data().getString("majorUpdate"));
  }

  @Test
  void clockDenominators() throws Exception {
    for (int i = 0; i < 13; i++) {
      d.now = java.time.Instant.parse("2026-05-22T13:00:00Z");
      as("alex");
      incident();
      as("tech");
      act("claim");
      act("start");
      if (i == 12) act("cancel", "reason", "Duplicate");
      else if (i < 10) {
        move(i == 9 ? 481 : 45);
        resolve();
      }
    }
    move(481);
    var x = Reports.summary(d, obj()).getJSONObject("finish");
    var exported =
        (byte[]) Distribution.api(d, "reports/drill", obj("ids", x.getJSONArray("completed")));
    assertEquals(11, new String(exported).lines().count());
    assertEquals(90, x.getInt("rate"));
    assertEquals(10, x.getJSONArray("completed").length());
    assertEquals(2, x.getJSONArray("overdue").length());
  }
}
