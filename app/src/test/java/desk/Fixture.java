package desk;

import static desk.Db.*;
import static org.junit.jupiter.api.Assertions.*;

import java.time.*;
import java.util.*;
import org.json.*;
import org.junit.jupiter.api.*;

class Fixture {
  static String base;
  Db d;
  String id;
  static String schema;

  @BeforeAll
  static void migrateTest() throws Exception {
    base = Db.url;
    if (!base.contains("127.0.0.1") && !base.contains("//db:"))
      throw new IllegalStateException("Tests require the local database");
    schema = "checks_" + UUID.randomUUID().toString().replace("-", "");
    Db.url = base + "?currentSchema=" + schema;
    Db.demo = true;
    migrate();
    try (var seed = new Db(Instant.now())) {
      Admin.seed(seed);
      seed.commit();
    }
  }

  @AfterAll
  static void dropTest() throws Exception {
    if (base == null || schema == null) return;
    Db.url = base;
    try (var drop = new Db(Instant.now())) {
      drop.run("drop schema " + schema + " cascade");
      drop.commit();
    }
  }

  @BeforeEach
  void setup() throws Exception {
    d = new Db(Instant.parse("2026-05-22T21:45:00Z"));
    as("alex");
  }

  @AfterEach
  void rollback() throws Exception {
    if (d != null) d.close();
  }

  void as(String actor) throws Exception {
    d.assume(actor, "test");
  }

  String create(JSONObject input) throws Exception {
    return id = Desk.create(d, input, random());
  }

  String incident() throws Exception {
    return create(
        obj(
            "kind",
            "INC",
            "service",
            "Network",
            "title",
            "Outage",
            "impact",
            "High",
            "urgency",
            "Medium",
            "description",
            "Slow link"));
  }

  JSONObject read() throws Exception {
    return Desk.detail(d, id);
  }

  JSONObject data() throws Exception {
    return read().getJSONObject("data");
  }

  void act(String action, Object... params) throws Exception {
    Desk.act(
        d,
        id,
        obj(params).put("version", Desk.get(d, id, false).getInt("version")).put("action", action));
  }

  void move(int minutes) {
    d.now = d.now.plusSeconds(minutes * 60L);
  }

  int count(String table) throws Exception {
    return d.one("select count(*) n from " + table).getInt("n");
  }

  void checkStatus(String expected) throws Exception {
    assertEquals(expected, read().getString("state"));
  }

  void resolve() throws Exception {
    act("resolve", "code", "Fixed", "resolution", "Service restored");
  }
}
