package desk;

import static desk.Db.*;

import java.io.*;
import java.sql.*;
import java.time.*;
import java.util.*;
import org.apache.commons.csv.*;
import org.json.*;

class Data {
  static List<String> fields =
      List.of(
          "external_id",
          "kind",
          "title",
          "service",
          "description",
          "impact",
          "urgency",
          "category",
          "started",
          "item",
          "answers",
          "team",
          "type",
          "tag",
          "class",
          "model",
          "vendor",
          "serial",
          "cost",
          "location",
          "purchased",
          "warranty",
          "renewal",
          "criticality",
          "article",
          "audience",
          "asset",
          "risk",
          "implementer",
          "validator",
          "start",
          "end",
          "test",
          "steps",
          "rollback",
          "success",
          "justification",
          "created",
          "related",
          "relation");

  static JSONObject parse(CSVRecord row, JSONObject mapping) {
    var input = obj();
    for (String key : fields) {
      String column = mapping.optString(key, key);
      if (row.isMapped(column) && !row.get(column).isBlank())
        input.put(
            key, key.equals("answers") ? new JSONObject(row.get(column)) : row.get(column).strip());
    }
    need(input, "external_id");
    need(input, "kind");
    return input;
  }

  static JSONObject ingest(Db d, JSONObject in) throws Exception {
    allow(d.role("data"));
    String csv = in.getString("csv");
    boolean commit = in.optBoolean("apply");
    check(csv.length() < 4000000, "Split this file into smaller batches");
    var format = CSVFormat.RFC4180.builder().setHeader().setSkipHeaderRecord(true).get();
    var errors = arr();
    var mapping = in.optJSONObject("mapping", obj());
    var ids = arr();
    var linked = new LinkedHashMap<String, JSONObject>();
    var marker = d.conn.setSavepoint();
    String source = d.source;
    d.source = "import";
    try (var parser = CSVParser.parse(csv, format)) {
      check(
          new HashSet<>(parser.getHeaderNames()).size() == parser.getHeaderNames().size(),
          "Duplicate column");
      for (CSVRecord row : parser) {
        check(row.getRecordNumber() <= 500, "Use 500 rows or fewer");
        var sp = d.conn.setSavepoint();
        try {
          var input = parse(row, mapping);
          String external = input.getString("external_id"), kind = input.getString("kind");
          if (d.one("select id from work where kind=? and external_id=?", kind, external) != null)
            throw new Fault(409, "Duplicate external ID");
          if (Set.of("INC", "REQ").contains(kind)) allow(d.role("agent"));
          String id = Desk.create(d, input, "import:" + hash(kind + "/" + external));
          allow(Desk.staff(d, Desk.get(d, id, false)));
          Instant created = input.has("created") ? time(input.getString("created")) : d.now;
          check(!created.isAfter(d.now), "Future creation time");
          d.run("update work set external_id=?,created=? where id=?", external, created, id);
          ids.put(obj("row", row.getRecordNumber(), "id", id, "external_id", external));
          if (input.has("related")) linked.put(id, input.put("row", row.getRecordNumber()));
        } catch (Exception e) {
          d.conn.rollback(sp);
          errors.put(
              obj(
                  "row",
                  row.getRecordNumber(),
                  "message",
                  e instanceof Fault ? e.getMessage() : "Invalid, duplicate or incomplete data"));
        }
      }
      for (var entry : linked.entrySet()) {
        var input = entry.getValue();
        String target = input.getString("related");
        var matches = d.rows("select * from work where id=? or external_id=?", target, target);
        var other = matches.optJSONObject(0);
        String rel = input.optString("relation", "related");
        if (matches.length() != 1
            || !Desk.visible(d, other)
            || other.getString("id").equals(entry.getKey())
            || !Set.of("affects", "related", "runs on", "depends on", "supports").contains(rel)) {
          errors.put(
              obj("row", input.getInt("row"), "message", "Invalid or unavailable related ID"));
          continue;
        }
        d.run(
            "insert into edges values(?,?,?,?) on conflict do nothing",
            entry.getKey(),
            other.getString("id"),
            rel,
            d.now);
      }
    } finally {
      d.source = source;
    }
    var result =
        obj(
            "valid",
            ids.length(),
            "errors",
            errors,
            "mapping",
            ids,
            "applied",
            commit && errors.isEmpty());
    if (!commit || !errors.isEmpty()) d.conn.rollback(marker);
    else {
      UUID batch = UUID.randomUUID();
      d.run("insert into import_log values(?,?,?,?)", batch, d.actor, d.now, result);
      d.audit(batch.toString(), "import", "Migration", null, obj("count", ids.length()));
    }
    return result;
  }

  static JSONObject retention(Db d, JSONObject in) throws SQLException {
    allow(d.role("admin"));
    if (in.optBoolean("apply")) {
      allow(d.role("retention"));
      d.one("select pg_advisory_xact_lock(890417)");
    }
    var settings = d.one("select version,value from settings where name='retention' for share");
    var policy = settings.getJSONObject("value");
    var days = policy.getJSONObject("days");
    var result = arr();
    boolean apply = in.optBoolean("apply");
    if (apply) {
      allow(policy.optBoolean("policyApproved"));
      need(in, "reason");
      check(
          Set.of("attachments", "surveys", "reports").contains(need(in, "class")),
          "This class supports preview only");
      if (in.getInt("version") != settings.getInt("version"))
        throw new Fault(409, "Policy changed. Preview again.");
    }
    for (String k :
        List.of("tickets", "attachments", "surveys", "reports", "integrations", "audit")) {
      check(days.getInt(k) > 0, "Retention must be positive");
      Instant cutoff = d.now.minusSeconds(days.getLong(k) * 86400);
      String table =
          switch (k) {
            case "tickets" -> "work";
            case "attachments" -> "files";
            case "reports" -> "snapshots";
            case "integrations" -> "connectors";
            case "audit" -> "history";
            default -> "surveys";
          };
      String condition =
          switch (k) {
            case "tickets" -> "state in ('Closed','Canceled','Rejected') and updated<?";
            case "integrations", "audit" -> "at<?";
            case "surveys" -> "expires<?";
            default -> "created<?";
          };
      String hold =
          switch (k) {
            case "tickets" -> "legal_hold";
            case "reports" ->
                "exists (select 1 from jsonb_array_elements(snapshots.snapshot->'rows') entry join"
                    + " work w on w.id=entry->>'id' where w.legal_hold)";
            case "attachments", "surveys", "integrations" ->
                "exists (select 1 from work w where w.id=" + table + ".record and w.legal_hold)";
            case "audit" ->
                "exists (select 1 from work w where w.id=history.object_id and w.legal_hold)";
            default -> "false";
          };
      var counts =
          d.one(
              "select count(*) eligible,count(*) filter(where "
                  + hold
                  + ") held from "
                  + table
                  + " where "
                  + condition,
              cutoff);
      counts.put("class", k);
      boolean removable = Set.of("attachments", "surveys", "reports").contains(k);
      if (apply && removable && k.equals(in.getString("class"))) {
        long expected = counts.getLong("eligible") - counts.getLong("held");
        check(
            expected > 0 && in.getLong("count") == expected,
            "Candidate count changed. Preview again.");
        var mark = d.conn.setSavepoint();
        try {
          int n =
              d.run("delete from " + table + " where " + condition + " and not " + hold, cutoff);
          if (n != expected) throw new SQLException("Changed candidates");
          counts.put("removed", n);
        } catch (SQLException error) {
          d.conn.rollback(mark);
          d.audit(
              "retention",
              "executeFailed",
              in.getString("reason"),
              null,
              obj("class", k, "expected", expected));
          return obj("failed", true, "rows", arr());
        }
      }
      result.put(counts.put("previewOnly", !removable));
    }
    if (apply) d.audit("retention", "execute", in.getString("reason"), null, obj("counts", result));
    return obj(
        "rows",
        result,
        "version",
        settings.getInt("version"),
        "permitted",
        policy.optBoolean("policyApproved") && d.role("retention"));
  }

  static Object api(Db d, String path, JSONObject in) throws Exception {
    if (path.equals("data/retention")) return retention(d, in);
    allow(d.role("data"));
    if (path.equals("data/template"))
      return String.join(",", fields).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    if (path.equals("data/import")) return ingest(d, in);
    if (path.equals("data/hold")) {
      d.one("select pg_advisory_xact_lock(890417)");
      String id = need(in, "id");
      var r = Desk.get(d, id, true);
      allow(Desk.staff(d, r));
      d.run("update work set legal_hold=? where id=?", in.getBoolean("hold"), id);
      d.audit(id, "holdData", need(in, "reason"), take(r, "legal_hold"), take(in, "hold"));
      return obj("saved", true);
    }
    var ids = Analytics.allowed(d, in, false);
    var rows = arr();
    for (Object o : d.rows("select * from work where " + Analytics.scoped + " order by id", ids)) {
      var r = Desk.project(d, (JSONObject) o);
      r.put("external_id", ((JSONObject) o).optString("external_id", r.getString("id")));
      var data = r.getJSONObject("data");
      var export =
          take(
              r,
              "id",
              "external_id",
              "kind",
              "title",
              "state",
              "priority",
              "created",
              "updated",
              "service",
              "owner",
              "team");
      for (String key : fields)
        if (data.has(key) && !export.has(key)) export.put(key, data.get(key));
      rows.put(export);
    }
    var columns = new ArrayList<>(fields);
    columns.addAll(List.of("state", "id", "owner", "priority", "updated"));
    d.audit("data", "export", "Bulk CSV", null, obj("total", rows.length()));
    return Distribution.csv(obj("columns", new JSONArray(columns), "rows", rows));
  }
}
