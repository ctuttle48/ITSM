package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Distribution {
  static final List<String> columns =
      List.of(
          "id",
          "kind",
          "team",
          "service",
          "priority",
          "state",
          "created",
          "updated",
          "owner",
          "title");

  static void validateOptions(JSONObject filters) {
    check(
        Set.of("kind", "service", "team", "priority", "state", "month")
            .contains(filters.optString("group", "state")),
        "Invalid group");
    check(
        Set.of("Records", "Distinct owners", "Mean completion minutes")
            .contains(filters.optString("aggregate", "Records")),
        "Choose a supported aggregation");
    check(
        Set.of("Table", "Bars", "Line").contains(filters.optString("chart", "Table")),
        "Choose table, bars or line");
    check(
        !filters.optString("chart").equals("Line") || filters.optString("group").equals("month"),
        "Group by month for a line chart");
    check(
        Set.of("Detail", "Summary").contains(filters.optString("output", "Detail")),
        "Choose a CSV format");
    if (filters.has("columns")) {
      JSONArray selected = filters.getJSONArray("columns");
      check(!selected.isEmpty() && selected.length() <= columns.size(), "Select report columns");
      for (Object key : selected) check(columns.contains(key), "Unknown field");
    }
  }

  static JSONObject query(Db d, JSONObject filters, Instant start, Instant end, boolean customer)
      throws SQLException {
    var ids = Analytics.allowed(d, filters, customer);
    String group = filters.optString("group", "state");
    validateOptions(filters);
    check(start.isBefore(end), "Check date range");
    String metric = customer ? "Records" : filters.optString("aggregate", "Records");
    var rows =
        d.rows(
            "select id,kind,team,service,priority,state,created,updated,owner,title, case when"
                + " state not in ('Canceled','Rejected') and data->'sla'->>'finishAt' is not null"
                + " then (data->'sla'->>'finish')::bigint end seconds from work where "
                + Analytics.scoped
                + " and created>=? and created<? order by created,id",
            ids,
            start,
            end);
    var groups = obj();
    var zone = ZoneId.of(d.cfg("organization").getString("zone"));
    var owners = new HashMap<String, Set<String>>();
    var minutes = new HashMap<String, DoubleSummaryStatistics>();
    for (Object x : rows) {
      var row = (JSONObject) x;
      String label =
          group.equals("month")
              ? YearMonth.from(time(row.getString("created")).atZone(zone)).toString()
              : row.getString(group);
      groups.increment(label);
      if (metric.equals("Distinct owners") && !row.isNull("owner"))
        owners.computeIfAbsent(label, k -> new HashSet<>()).add(row.getString("owner"));
      if (metric.equals("Mean completion minutes") && !row.isNull("seconds"))
        minutes
            .computeIfAbsent(label, k -> new DoubleSummaryStatistics())
            .accept(row.getLong("seconds") / 60.0);
      row.remove("seconds");
    }
    if (customer) return obj("groups", groups, "total", rows.length());
    var requested = filters.optJSONArray("columns", new JSONArray(columns));
    for (String label : groups.keySet()) {
      if (metric.equals("Distinct owners"))
        groups.put(label, owners.getOrDefault(label, Set.of()).size());
      if (metric.equals("Mean completion minutes"))
        groups.put(
            label,
            minutes.containsKey(label)
                ? Math.round(10 * minutes.get(label).getAverage()) / 10.0
                : "No data");
    }
    return obj(
        "aggregate",
        metric,
        "group",
        group,
        "output",
        filters.optString("output", "Detail"),
        "rows",
        rows,
        "groups",
        groups,
        "columns",
        requested,
        "total",
        rows.length(),
        "from",
        start.toString(),
        "to",
        end.toString());
  }

  static String csvCell(String raw) {
    String v = raw.replace("\0", "");
    if (v.stripLeading().matches("(?s)^[=+@-].*") || v.startsWith("\t") || v.startsWith("\r"))
      v = "'" + v;
    return "\"" + v.replace("\"", "\"\"") + "\"";
  }

  static byte[] csv(JSONObject snapshot) {
    if (snapshot.optString("output").equals("Summary")) {
      var groups = snapshot.getJSONObject("groups");
      var items = arr();
      String group = snapshot.getString("group"), metric = snapshot.getString("aggregate");
      for (String key : new TreeSet<>(groups.keySet()))
        items.put(obj(group, key, metric, groups.get(key)));
      return csv(obj("rows", items, "columns", arr(group, metric)));
    }
    StringBuilder out = new StringBuilder();
    var keys = snapshot.getJSONArray("columns");
    var rows = snapshot.getJSONArray("rows");
    for (int n = -1; n < rows.length(); n++) {
      for (int i = 0; i < keys.length(); i++) {
        if (i > 0) out.append(",");
        var k = keys.getString(i);
        out.append(csvCell(n < 0 ? k : rows.getJSONObject(n).optString(k)));
      }
      out.append("\r\n");
    }
    return out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
  }

  static Instant[] period(Instant now, String unit, String zone) {
    var tz = ZoneId.of(zone);
    var end = now.atZone(tz).toLocalDate().withDayOfMonth(1);
    boolean quarter = unit.equals("quarterly");
    if (quarter) end = end.minusMonths((end.getMonthValue() - 1) % 3);
    return new Instant[] {
      end.minusMonths(quarter ? 3 : 1).atStartOfDay(tz).toInstant(),
      end.atStartOfDay(tz).toInstant()
    };
  }

  static void schedule(Db d) throws SQLException {
    for (Object item :
        d.rows("select * from report_defs where not paused for update skip locked")) {
      var report = (JSONObject) item;
      var def = report.getJSONObject("definition");
      if (!def.has("frequency")) continue;
      var local = d.now.atZone(ZoneId.of(def.getString("zone")));
      if (local.getDayOfMonth() < def.getInt("day")
          || local.getDayOfMonth() == def.getInt("day")
              && local.toLocalTime().isBefore(LocalTime.parse(def.getString("time")))) continue;
      if (def.optString("frequency").equals("quarterly") && (local.getMonthValue() - 1) % 3 != 0)
        continue;
      enqueue(d, report);
    }
  }

  static void enqueue(Db d, JSONObject report) throws SQLException {
    var def = report.getJSONObject("definition");
    if (def.has("kind") && !d.cfg("modules").optBoolean(def.getString("kind"))) return;
    Instant[] range =
        period(d.now, def.optString("frequency", "monthly"), def.optString("zone", "UTC"));
    for (Object who : def.getJSONArray("recipients"))
      d.job(
          "report/" + report.getString("id") + "/" + who + "/" + range[0],
          "report",
          obj(
              "id",
              report.getString("id"),
              "to",
              who,
              "start",
              range[0].toString(),
              "end",
              range[1].toString()),
          d.now);
  }

  static void generate(Db d, JSONObject payload) throws SQLException {
    var report =
        d.one("select * from report_defs where id=?::uuid and not paused", payload.getString("id"));
    if (report == null) return;
    var def = report.getJSONObject("definition");
    String recipient = payload.getString("to");
    if (!contains(def.getJSONArray("recipients"), recipient)) return;
    if (def.has("kind") && !d.cfg("modules").optBoolean(def.getString("kind")))
      throw new Fault(409, "Module disabled");
    String actor = d.actor, source = d.source;
    var profile = d.profile;
    Instant start = time(payload.getString("start")), end = time(payload.getString("end"));
    JSONObject snapshot;
    try {
      d.assume(report.getString("creator"), "schedule");
      allow(d.role("reports"));
      d.assume(recipient, "schedule");
      snapshot = query(d, def, start, end, false);
    } finally {
      d.actor = actor;
      d.profile = profile;
      d.source = source;
    }
    var id = UUID.randomUUID();
    if (d.run(
            "insert into snapshots values(?,?::uuid,?,?,?,?,?,?) on conflict do nothing",
            id,
            report.getString("id"),
            recipient,
            start,
            end,
            d.now,
            d.now.plusSeconds(d.cfg("reporting").getLong("linkHours") * 3600),
            snapshot)
        == 0) return;
    String link = env("ITSM_BASE", "http://127.0.0.1:8090") + "/#download/" + id;
    d.run(
        "insert into notices(event,recipient,ref,message,created) values(?,?,?,?,?)",
        "report/" + id,
        recipient,
        id.toString(),
        "Report available " + link,
        d.now);
    d.job("delivery/" + id, "mail", obj("event", "report/" + id, "to", recipient), d.now);
    d.audit(
        id.toString(),
        "report",
        "Snapshot generated",
        null,
        obj("recipient", recipient, "period", start.toString(), "total", snapshot.getInt("total")));
  }

  static void canDownload(Db d, JSONObject snap) throws SQLException {
    allow(
        snap != null
            && d.actor.equals(snap.getString("recipient"))
            && d.role("reports")
            && time(snap.getString("expires")).isAfter(d.now));
    for (Object o : snap.getJSONObject("snapshot").getJSONArray("rows")) {
      var r = (JSONObject) o;
      allow(Reports.permitted(d, r) && Reports.permitted(d, Desk.get(d, r.getString("id"), false)));
    }
  }

  static byte[] download(Db d, String id) throws SQLException {
    var snap = d.one("select * from snapshots where id=?::uuid", id);
    canDownload(d, snap);
    d.audit(id, "export", "Downloaded scoped snapshot", null, null);
    return csv(snap.getJSONObject("snapshot"));
  }

  static Object api(Db d, String path, JSONObject in) throws SQLException {
    if (path.equals("reports/customer"))
      return query(d, in, Instant.EPOCH, d.now.plusSeconds(1), true);
    allow(d.role("reports"));
    if (path.equals("reports/drill")) {
      var ids = in.getJSONArray("ids");
      var authorized = Analytics.allowed(d, obj(), false);
      for (Object id : ids) allow(contains(authorized, id));
      var rows =
          d.rows(
              "select id,kind,state,team,service,priority,created,data->'sla' c from work where "
                  + Analytics.scoped
                  + " order by id",
              ids);
      for (Object o : rows) {
        var row = (JSONObject) o;
        var c = row.optJSONObject("c");
        if (c == null) continue;
        Clocks.advance(c, d.now);
        for (String name : List.of("first", "finish")) {
          row.put(name + "Seconds", c.getLong(name));
          row.put(name + "TargetSeconds", c.getJSONObject("rule").getLong(name) * 60);
          row.put(name + "Stopped", c.optString(name + "At"));
        }
      }
      d.audit("report", "export", "Drill-down CSV", null, obj("rows", rows.length()));
      return csv(
          obj(
              "rows",
              rows,
              "columns",
              arr(
                  "id",
                  "kind",
                  "team",
                  "service",
                  "priority",
                  "state",
                  "created",
                  "firstSeconds",
                  "firstTargetSeconds",
                  "firstStopped",
                  "finishSeconds",
                  "finishTargetSeconds",
                  "finishStopped")));
    }
    if (path.equals("reports/summary")) {
      var defs = arr();
      for (Object o : d.rows("select * from report_defs")) {
        var row = (JSONObject) o;
        if (row.getString("creator").equals(d.actor)) defs.put(row);
        else if (d.group(row.getJSONObject("definition").optString("sharedWith"))) {
          var safe = copy(row.getJSONObject("definition"));
          safe.remove("recipients");
          defs.put(obj("name", row.getString("name"), "definition", safe));
        }
      }
      return obj(
          "definitions",
          defs,
          "runs",
          d.rows(
              "select id,period_start,period_end,expires,created,snapshot->>'total' total from"
                  + " snapshots where recipient=? order by created desc",
              d.actor));
    }
    if (path.equals("reports/save")) {
      var def =
          take(
              in,
              "frequency",
              "zone",
              "time",
              "day",
              "columns",
              "service",
              "kind",
              "group",
              "aggregate",
              "chart",
              "output",
              "priority",
              "team",
              "department",
              "sharedWith",
              "recipients");
      validateOptions(def);
      if (def.has("frequency")) {
        ZoneId.of(need(def, "zone"));
        LocalTime.parse(need(def, "time"));
        check(
            Set.of("monthly", "quarterly").contains(def.getString("frequency"))
                && def.getInt("day") > 0
                && def.getInt("day") <= 28,
            "Check schedule");
      }
      if (!def.has("recipients")) def.put("recipients", arr(d.actor));
      for (Object x : def.getJSONArray("recipients"))
        check(d.person(x.toString()) != null, "Unknown recipient");
      String id = UUID.randomUUID().toString();
      d.run(
          "insert into report_defs(id,creator,name,definition,created) values(?::uuid,?,?,?,?)",
          id,
          d.actor,
          need(in, "name"),
          def,
          d.now);
      d.audit(id, "reportSaved", "Definition created", null, def);
      return obj("id", id);
    }
    if (path.equals("reports/run") || path.equals("reports/pause")) {
      var r =
          d.one(
              "select * from report_defs where id=?::uuid and creator=?", need(in, "id"), d.actor);
      allow(r != null);
      if (path.endsWith("pause"))
        d.run("update report_defs set paused=not paused where id=?::uuid", in.getString("id"));
      else {
        check(!r.getBoolean("paused"), "Schedule paused");
        enqueue(d, r);
      }
      d.audit(in.getString("id"), path, "Report administration", null, null);
      return obj("saved", true);
    }
    Instant[] range =
        in.has("frequency")
            ? period(d.now, in.getString("frequency"), need(in, "zone"))
            : new Instant[] {
              time(in.optString("from", "2000-01-01T00:00:00Z")),
              time(in.optString("to", d.now.plusSeconds(1).toString()))
            };
    var snap = query(d, in, range[0], range[1], false);
    if (path.equals("reports/csv")) {
      d.audit("report", "export", "CSV", null, obj("total", snap.getInt("total")));
      return csv(snap);
    }
    return snap;
  }
}
