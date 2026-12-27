package desk;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.json.*;

public class Db implements AutoCloseable {
  static String env(String key, String fallback) {
    return System.getenv().getOrDefault(key, fallback);
  }

  static String url = env("ITSM_DB", "jdbc:postgresql://localhost:5432/desk");
  static String user = env("PGUSER", "itsm"), password = env("PGPASSWORD", "");
  static boolean demo = Boolean.parseBoolean(env("ITSM_DEMO", "false"));

  static void migrate() {
    Flyway.configure().dataSource(url, user, password).load().migrate();
  }

  static class Fault extends RuntimeException {
    int status;

    Fault(int status, String message) {
      super(message);
      this.status = status;
    }
  }

  static void check(boolean ok, String why) {
    if (!ok) throw new Fault(422, why);
  }

  static void allow(boolean ok) {
    if (!ok) throw new Fault(403, "Access denied");
  }

  static String need(JSONObject o, String key) {
    String s = o.optString(key, "").strip();
    check(!s.isEmpty() && s.length() <= 5000 && !s.contains("\0"), "Provide a valid " + key);
    return s;
  }

  static JSONObject obj(Object... fields) {
    var out = new JSONObject();
    for (int i = 0; i < fields.length; i += 2)
      out.put((String) fields[i], fields[i + 1] == null ? JSONObject.NULL : fields[i + 1]);
    return out;
  }

  static JSONArray arr(Object... items) {
    return new JSONArray(Arrays.asList(items));
  }

  static JSONObject copy(JSONObject o) {
    return new JSONObject(o.toString());
  }

  static JSONObject take(JSONObject o, String... keys) {
    var out = new JSONObject();
    for (String key : keys) if (o.has(key)) out.put(key, o.get(key));
    return out;
  }

  static boolean contains(JSONArray a, Object v) {
    return a != null && a.toList().contains(v);
  }

  static Instant time(String s) {
    try {
      return OffsetDateTime.parse(s).toInstant();
    } catch (Exception e) {
      throw new Fault(422, "Expected timestamp with time zone");
    }
  }

  static String hash(String s) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
    } catch (Exception e) {
      throw new IllegalStateException(e);
    }
  }

  static String random() {
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  final Connection conn;
  Instant now;
  String actor = "system", source = "worker";
  JSONObject profile = new JSONObject();

  Db(Instant now) throws SQLException {
    this.now = now;
    conn = DriverManager.getConnection(url, user, password);
    conn.setAutoCommit(false);
    try (var st = conn.createStatement()) {
      st.execute("set local time zone 'UTC'");
    }
  }

  public void close() throws SQLException {
    try {
      conn.rollback();
    } finally {
      conn.close();
    }
  }

  void commit() throws SQLException {
    conn.commit();
  }

  PreparedStatement statement(String sql, Object... args) throws SQLException {
    var p = conn.prepareStatement(sql);
    int i = 0;
    for (var a : args) {
      i++;
      if (a instanceof JSONObject || a instanceof JSONArray)
        p.setObject(i, a.toString(), Types.OTHER);
      else if (a == null || a == JSONObject.NULL) p.setObject(i, null);
      else if (a instanceof Instant t) p.setTimestamp(i, Timestamp.from(t));
      else p.setObject(i, a);
    }
    return p;
  }

  int run(String sql, Object... args) throws SQLException {
    try (var p = statement(sql, args)) {
      return p.executeUpdate();
    }
  }

  JSONArray rows(String sql, Object... args) throws SQLException {
    var result = new JSONArray();
    try (var p = statement("select row_to_json(q)::text from (" + sql + ") q", args);
        var rs = p.executeQuery()) {
      while (rs.next()) result.put(new JSONObject(rs.getString(1)));
    }
    return result;
  }

  JSONObject one(String sql, Object... args) throws SQLException {
    return rows(sql, args).optJSONObject(0);
  }

  JSONObject cfg(String key) throws SQLException {
    var row = one("select value from settings where name=?", key);
    if (row == null) throw new Fault(404, "Unknown setting");
    return row.getJSONObject("value");
  }

  JSONObject person(String id) throws SQLException {
    return one("select id,name,email,profile,revision,active from people where id=?", id);
  }

  void assume(String id, String via) throws SQLException {
    var p = person(id);
    allow(p != null && p.getBoolean("active"));
    actor = id;
    profile = p.getJSONObject("profile");
    source = via;
  }

  boolean role(String name) {
    return contains(profile.optJSONArray("roles"), name);
  }

  boolean group(String team) {
    return contains(profile.optJSONArray("groups"), team);
  }

  boolean staff(String team, String kind) {
    return group(team) && contains(profile.optJSONArray("modules"), kind) && role("agent");
  }

  void audit(String id, String action, String reason, Object before, Object after)
      throws SQLException {
    run(
        "insert into history(at,actor,object_id,action,reason,source,previous,following)"
            + " values(?,?,?,?,?,?,?,?)",
        now,
        actor,
        id,
        action,
        reason,
        source,
        before,
        after);
  }

  void job(String token, String kind, JSONObject data, Instant due) throws SQLException {
    run(
        "insert into jobs(token,kind,payload,due) values(?,?,?,?) on conflict(token) do nothing",
        token,
        kind,
        data,
        due);
  }
}
