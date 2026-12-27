package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Analytics {
  static Object score(JSONObject k, JSONArray members) {
    var metric = k.getString("metric");
    if (members.isEmpty()) return "No data";
    var values = new ArrayList<Double>();
    for (Object v : members) values.add(((JSONObject) v).getDouble("value"));
    if (metric.equals("restore")) {
      Collections.sort(values);
      int n = values.size();
      return Math.round((values.get((n - 1) / 2) + values.get(n / 2)) * 5.0) / 10.0;
    }
    return Math.round(
            values.stream().mapToDouble(Double::doubleValue).average().orElseThrow() * 1000.0)
        / 10.0;
  }

  static String label(JSONObject def, Object score) {
    if (!(score instanceof Number n)) return "No data";
    int dir = "low".equals(def.getString("direction")) ? -1 : 1;
    return dir * n.doubleValue() >= dir * def.getDouble("target")
        ? "Target met"
        : dir * n.doubleValue() >= dir * def.getDouble("minimum")
            ? "Minimum only"
            : "Below minimum";
  }

  static JSONArray allowed(Db d, JSONObject q, boolean customer) throws SQLException {
    var ids = arr();
    var policy = d.cfg("reporting");
    if (customer) allow(policy.optBoolean("customers"));
    else allow(d.role("reports"));
    for (Object x :
        d.rows(
            "select w.id,w.kind,w.team,w.service,w.state,w.priority,w.requester,"
                + " p.profile->>'department' department from work w join people p on"
                + " p.id=w.requester")) {
      var r = (JSONObject) x;
      if (!Reports.filter(r, q)) continue;
      boolean eligible =
          customer
              ? Set.of("INC", "REQ").contains(r.getString("kind"))
                  && (Desk.own(d, r)
                      || contains(policy.optJSONArray("departmentGrants"), d.actor)
                          && d.profile.optString("department").equals(r.optString("department")))
              : Reports.permitted(d, r);
      if (eligible) ids.put(r.getString("id"));
    }
    return ids;
  }

  static String scoped = "id in (select jsonb_array_elements_text(?::jsonb))";

  // Options come from the full authorized set. The stage totals use creation dates,
  // but KPI observations may come from work opened before the reporting window.
  private record ExecutiveScope(JSONArray ids, JSONArray workflows, JSONObject options) {}

  private static ExecutiveScope executiveScope(Db d, JSONObject q, Instant start, Instant end)
      throws SQLException {
    var permitted = allowed(d, obj(), false);
    var ids = arr();
    var workflows = arr();
    var options = obj();
    var teams = new HashMap<String, Set<String>>();
    var items = new HashMap<String, Map<String, JSONObject>>();
    for (String kind : List.of("INC", "REQ", "CHG")) {
      teams.put(kind, new TreeSet<>());
      items.put(kind, new LinkedHashMap<>());
      options.put(kind, obj("total", 0));
    }
    String ci = q.optString("ci"), impact = q.optString("impact"), risk = q.optString("risk");
    for (Object o :
        d.rows(
            """
            with permitted as (select jsonb_array_elements_text(?::jsonb) id),
            affected as (
              select e.src, json_agg(json_build_object('id',a.id,'title',a.title,'tag',a.data->>'tag') order by a.id) items
              from edges e join work a on a.id=e.dst join permitted p on p.id=a.id
              where e.relation='affects' and a.kind in ('CI','AST') group by e.src
            )
            select w.id,w.title,w.kind,w.state,w.team,w.owner,w.priority,w.requester,w.service,
                   p.profile->>'department' department, w.created>=? and w.created<? in_period,
                   case when w.kind='INC' then w.data->>'impact' end impact,
                   case when w.kind='CHG' then w.data->>'risk' end risk, a.items
            from work w join permitted s on s.id=w.id join people p on p.id=w.requester
            left join affected a on a.src=w.id order by w.updated desc,w.id
            """,
            permitted,
            start,
            end)) {
      var r = (JSONObject) o;
      String kind = r.getString("kind");
      boolean inPeriod = options.has(kind) && r.getBoolean("in_period");
      var linked = arr();
      if (options.has(kind)) {
        if (inPeriod) options.getJSONObject(kind).increment("total");
        teams.get(kind).add(r.getString("team"));
        if (r.optJSONArray("items") != null) {
          for (Object value : r.getJSONArray("items")) {
            var item = (JSONObject) value;
            String id = item.getString("id");
            items.get(kind).put(id, item);
            linked.put(id);
          }
        }
      }
      if (!Reports.filter(r, q)
          || !impact.isEmpty() && !impact.equals(r.optString("impact"))
          || !risk.isEmpty() && !risk.equals(r.optString("risk"))
          || !ci.isEmpty() && !contains(linked, ci)) continue;
      ids.put(r.getString("id"));
      if (inPeriod)
        workflows.put(
            take(r, "id", "title", "kind", "state", "team", "owner", "priority", "impact", "risk")
                .put("items", linked));
    }
    for (String kind : options.keySet()) {
      options
          .getJSONObject(kind)
          .put("teams", new JSONArray(teams.get(kind)))
          .put("items", new JSONArray(items.get(kind).values()));
    }
    return new ExecutiveScope(ids, workflows, options);
  }

  static JSONObject executive(Db d, JSONObject q) throws SQLException {
    ZoneId zone = ZoneId.of(d.cfg("organization").getString("zone"));
    YearMonth end =
        YearMonth.parse(q.optString("month", YearMonth.from(d.now.atZone(zone)).toString()));
    int width = q.optString("period").equals("quarter") ? 3 : 1;
    var first = end.minusMonths(width - 1);
    var scope =
        executiveScope(
            d,
            q,
            first.atDay(1).atStartOfDay(zone).toInstant(),
            end.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant());
    var ids = scope.ids();
    var result = arr();
    for (Object o : d.cfg("reporting").getJSONArray("kpis")) {
      var k = (JSONObject) o;
      String kind = k.getString("kind"), metric = k.getString("metric");
      if (!q.optString("kind").isEmpty() && !kind.equals(q.getString("kind"))) continue;
      var periods = new HashMap<YearMonth, JSONArray>();
      for (Object x :
          d.rows(
              "select id,state,created,updated,data from work where "
                  + scoped
                  + " and kind=? and state not in ('Canceled','Rejected')",
              ids,
              kind)) {
        var row = (JSONObject) x;
        var data = row.getJSONObject("data");
        String id = row.getString("id");
        String at = row.getString("created");
        double value = 0;
        switch (metric) {
          case "first", "finish" -> {
            var c = data.optJSONObject("sla");
            if (c == null || !c.has(metric + "At")) continue;
            at = c.getString(metric + "At");
            value = c.getLong(metric) <= c.getJSONObject("rule").getLong(metric) * 60 ? 1 : 0;
          }
          case "restore" -> {
            if (!data.has("restored")) continue;
            at = data.getString("restored");
            value = Duration.between(time(data.getString("started")), time(at)).getSeconds() / 60.0;
          }
          case "success" -> {
            if (!row.getString("state").equals("Closed")) continue;
            at = data.getString("actualEnd");
            value = data.optBoolean("passed") ? 1 : 0;
          }
          case "assigned" -> value = row.getString("state").equals("Assigned") ? 1 : 0;
          case "resolved" ->
              value = Set.of("Resolved", "Closed").contains(row.getString("state")) ? 1 : 0;
          case "helpful" -> {
            for (Object rating : d.rows("select at,helpful from ratings where id=?", id)) {
              var v = (JSONObject) rating;
              periods
                  .computeIfAbsent(YearMonth.from(time(v.getString("at")).atZone(zone)), m -> arr())
                  .put(obj("id", id, "value", v.getBoolean("helpful") ? 1 : 0));
            }
            continue;
          }
          default -> throw new Fault(422, "Unknown KPI");
        }
        periods
            .computeIfAbsent(YearMonth.from(time(at).atZone(zone)), m -> arr())
            .put(obj("id", id, "value", value));
      }
      var months = arr();
      for (int i = 11; i >= 0; i--) {
        var month = end.minusMonths(i);
        var items = periods.getOrDefault(month, arr());
        var v = score(k, items);
        months.put(
            obj("month", month.toString(), "value", v, "status", label(k, v), "members", items));
      }
      var current = arr();
      var prior = arr();
      for (int i = 0; i < 2 * width; i++)
        for (Object member : months.getJSONObject(11 - i).getJSONArray("members"))
          (i < width ? current : prior).put(member);
      Object v = score(k, current), p = score(k, prior);
      result.put(
          copy(k)
              .put("months", months)
              .put("current", v)
              .put("status", label(k, v))
              .put(
                  "delta",
                  v instanceof Number n && p instanceof Number m
                      ? Math.round((n.doubleValue() - m.doubleValue()) * 10) / 10.0
                      : "No data"));
    }
    return obj(
        "rows",
        result,
        "workflows",
        scope.workflows(),
        "options",
        scope.options(),
        "startMonth",
        first.toString(),
        "endMonth",
        end.toString());
  }

  static JSONArray metrics(Db d, JSONObject q) throws SQLException {
    JSONArray ids = allowed(d, q, false);
    var range = Reports.window(d, q);
    Instant end = range.end(), start = range.start();
    Instant asOf = end.isBefore(d.now) ? end : d.now;
    return d.rows(
        """
        with records as (
          select w.*, w.created>=? as opened, (select following->>'state' from history h where h.object_id=w.id and following->>'state' is not null and h.at<? order by h.at desc,seq desc limit 1) as was
          from work w where w.id in (select jsonb_array_elements_text(?::jsonb)) and w.created<?
        ), flags as (
        select id,kind,unnest(array[
          case when opened then 'Opened' end,
          case when kind in ('INC','REQ','PRB') and was not in ('Resolved','Fulfilled','Closed','Canceled','Rejected') then 'Backlog at period end' end,
          case when opened and kind='INC' and data->>'major'='true' then 'Major incidents' end,
          case when opened and data->>'reopens' is not null then 'Reopened' end,
          case when kind='REQ' and exists(select 1 from tasks t where t.record=r.id and status not in ('Done','Canceled') and due<?) then 'Overdue tasks' end,
          case when opened and kind='CHG' and data->>'type'='Emergency' then 'Emergency changes' end,
          case when opened and kind='CHG' and data->>'rollbackEvidence' is not null then 'Rolled back' end,
          case when kind='PRB' and data->>'known'='true' then 'Known errors' end,
          case when kind='PRB' and (data->>'due')::timestamptz<? and state not in ('Resolved','Closed') then 'Overdue actions' end,
          case when kind='KB' and state='Review due' then 'Reviews due' end,
          case when kind='KB' and exists(select 1 from activity a where a.id=r.id and event='view' and a.at>=? and a.at<?) then 'Articles viewed' end,
          case when kind='AST' and state='In stock' then 'Unassigned inventory' end,
          case when kind='AST' and state='Assigned' and nullif(data->>'returnDue','')::date<?::date then 'Overdue returns' end,
          case when kind='AST' and nullif(data->>'warranty','')::date between ?::date and ?::date+30 then 'Warranty within 30 days' end,
          case when kind='AST' and nullif(data->>'warranty','')::date between ?::date and ?::date+60 then 'Warranty within 60 days' end,
          case when kind='AST' and nullif(data->>'warranty','')::date between ?::date and ?::date+90 then 'Warranty within 90 days' end
        ]) metric from records r)
        select kind,metric,count(*) n,json_agg(id) ids from flags where metric is not null group by kind,metric order by kind,metric
        """,
        start,
        end,
        ids,
        end,
        asOf, asOf, start, end,
        asOf, asOf, asOf, asOf, asOf, asOf, asOf);
  }
}
