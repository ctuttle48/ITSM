package desk;

import static desk.Db.*;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.json.*;

class Reports {
  // Reporting teams grant access to report rows, never to ticket operations.
  static boolean permitted(Db d, JSONObject row) {
    return d.role("reports")
        && (Desk.staff(d, row)
            || (contains(d.profile.optJSONArray("reportTeams"), row.getString("team"))
                && contains(d.profile.optJSONArray("modules"), row.getString("kind"))));
  }

  record Window(Instant start, Instant end) {}

  static Window window(Db d, JSONObject q) throws SQLException {
    if (q.has("month")) {
      var zone = ZoneId.of(d.cfg("organization").getString("zone"));
      try {
        var month = YearMonth.parse(q.getString("month"));
        return new Window(
            month.atDay(1).atStartOfDay(zone).toInstant(),
            month.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant());
      } catch (DateTimeException e) {
        throw new Fault(422, "Choose a valid month");
      }
    }
    Instant start = time(q.optString("from", "2000-01-01T00:00:00Z")),
        end = time(q.optString("to", d.now.plusSeconds(1).toString()));
    check(start.isBefore(end), "Check date range");
    return new Window(start, end);
  }

  static boolean filter(JSONObject r, JSONObject q) {
    for (String k :
        new String[] {"kind", "service", "team", "priority", "state", "requester", "department"})
      if (!q.optString(k).isEmpty() && !r.optString(k).equals(q.getString(k))) return false;
    return true;
  }

  static boolean atRisk(JSONObject row) {
    if (Desk.terminal.contains(row.getString("state"))) return false;
    var c = row.getJSONObject("data").optJSONObject("sla");
    if (c == null) return false;
    for (String n : new String[] {"first", "finish"})
      if (!c.has(n + "At") && c.getLong(n) * 100 >= c.getJSONObject("rule").getLong(n) * 4500)
        return true;
    return false;
  }

  static JSONObject summary(Db d, JSONObject q) throws SQLException {
    var ids = Analytics.allowed(d, q, false);
    var range = window(d, q);
    Instant start = range.start(), end = range.end();
    Instant asOf = end.isBefore(d.now) ? end : d.now;
    String scope = "id in (select jsonb_array_elements_text(?::jsonb))";
    var breakdown =
        d.rows(
            "select state,count(*) n,json_agg(id order by id) ids from work where "
                + scope
                + " and created>=? and created<? group by state order by state",
            ids,
            start,
            end);
    var totals = obj("states", breakdown);
    for (String n : new String[] {"first", "finish"}) {
      var met = arr();
      var completed = arr();
      var open = arr();
      for (Object o :
          d.rows(
              "select id,state,created,data->'sla' c from work where "
                  + scope
                  + " and state not in ('Canceled','Rejected') and data->'sla' is not null",
              ids)) {
        var r = (JSONObject) o;
        String id = r.getString("id");
        var c = r.getJSONObject("c");
        Clocks.advance(c, asOf);
        long elapsed = c.getLong(n), target = c.getJSONObject("rule").getLong(n) * 60;
        if (c.has(n + "At")) {
          Instant t = time(c.getString(n + "At"));
          if (!t.isBefore(start) && t.isBefore(end)) {
            completed.put(id);
            if (elapsed <= target) met.put(id);
          }
        } else if (elapsed >= target && !Desk.terminal.contains(r.getString("state"))
            && !time(r.getString("created")).isBefore(start)
            && time(r.getString("created")).isBefore(end)) open.put(id);
      }
      totals.put(
          n,
          obj(
              "completed",
              completed,
              "met",
              met,
              "overdue",
              open,
              "rate",
              percent(met.length(), completed.length())));
    }
    totals.put(
        "feedback",
        d.rows(
            """
            select w.kind,w.service,w.team,count(*) invites,count(score) responses,
            round(100.0*count(score)/count(*),1) response,
            round(100.0*count(*) filter(where score>=4)/nullif(count(score),0),1) satisfied
            from surveys s join work w on w.id=s.record where w.id in (select jsonb_array_elements_text(?::jsonb))
            and invited>=? and invited<? group by w.kind,w.service,w.team
            """,
            ids,
            start,
            end));
    totals.put(
        "breakdowns",
        d.rows(
            """
            with data as (select w.*,case kind when 'INC' then priority when 'REQ' then data->>'item'
            when 'CHG' then concat(data->>'type',' / ',data->>'risk') when 'AST' then data->>'class'
            when 'KB' then data->>'audience' when 'CI' then data->>'type'
            when 'PRB' then case when data->>'known'='true' then 'Known error' else 'Investigation' end end category
            from work w where id in (select jsonb_array_elements_text(?::jsonb)) and created>=? and created<?)
            select kind,category,state,count(*) n,json_agg(id) ids from data group by kind,category,state order by kind,state
            """,
            ids,
            start,
            end));
    totals.put(
        "trend",
        d.rows(
            """
            with scope as (select * from work where id in (select jsonb_array_elements_text(?::jsonb))),
            points as (
               select id,kind,created t,'Opened' label from scope
               union all select id,kind,(data->'sla'->>'finishAt')::timestamptz,'Completed' from scope where kind in ('INC','REQ') and state not in ('Canceled','Rejected')
               union all select id,kind,(data->>'actualEnd')::timestamptz,'Completed' from scope where kind='CHG' and state='Closed'
            ) select to_char(t at time zone ?,'YYYY-MM') as month,kind,label,count(*) n,json_agg(id) ids from points
              where t>=? and t<? group by month,kind,label order by month desc,kind,label
            """,
            ids,
            d.cfg("organization").getString("zone"),
            start,
            end));
    totals.put(
        "operations",
        d.rows(
            """
            with allowed as (select jsonb_array_elements_text(?::jsonb) id),
            scope as (select * from work where id in (select id from allowed) and created>=? and created<?),
            links as (select * from edges where src in (select id from allowed) and dst in (select id from allowed)),
            valueset as (
            select id,kind,'Open age (hours)' label,extract(epoch from (?::timestamptz-created))/3600 v from scope where kind in ('PRB','INC') and state not in ('Canceled','Rejected','Closed','Resolved')
            union all select id,kind,'Time to restore (minutes)',extract(epoch from ((data->>'restored')::timestamptz-(data->>'started')::timestamptz))/60 from scope where kind='INC'
            union all select id,kind,'Fulfillment (eligible hours)',(data->'sla'->>'finish')::numeric/3600 from scope where kind='REQ' and state in ('Fulfilled','Closed')
            union all select id,kind,'Approval wait (hours)',(select sum(extract(epoch from closed-opened))/3600 from approvals where record=s.id) from scope s where kind='REQ'
            union all select id,kind,'Time to cause (hours)',(select extract(epoch from (min(at)-s.created))/3600 from history where object_id=s.id and action='plan') from scope s where kind='PRB'
            union all select id,kind,'Success %',case when data->>'passed'='true' then 100 else 0 end from scope where kind='CHG' and state='Closed'
            union all select id,kind,'Rollback %',case when data->>'rollbackEvidence' is not null then 100 else 0 end from scope where kind='CHG' and state='Closed'
            union all select id,kind,'Linked incidents',(select count(*) from links where src=s.id and dst like 'INC-%' or dst=s.id and src like 'INC-%') from scope s where kind in ('CHG','PRB')
            union all select id,kind,'Article views',(select count(*) from activity where id=s.id) from scope s where kind='KB'
            union all select id,kind,'Helpful votes',(select count(*) from ratings where id=s.id and helpful) from scope s where kind='KB'
            union all select id,kind,'Linked tickets',(select count(*) from links where src=s.id and dst ~ '^(INC|REQ)-' or dst=s.id and src ~ '^(INC|REQ)-') from scope s where kind='KB'
            union all select id,kind,'License use %',(select count(*)*100.0 from licenses where asset=s.id)/nullif((data->>'seats')::int,0) from scope s where kind='AST'
            )
            select kind,label,count(*) n,round(avg(v),1) mean,round(sum(v),1) total,
            round((percentile_cont(0.5) within group(order by v))::numeric,1) median,json_agg(id) ids
            from valueset where v is not null group by kind,label order by kind,label
            """,
            ids, start, end, asOf));
    return totals;
  }

  static Object percent(int n, int total) {
    return total == 0 ? "No data" : Math.round(1000.0 * n / total) / 10.0;
  }
}
