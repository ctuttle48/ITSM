package desk;

import static desk.Db.*;

import java.time.*;
import org.json.*;

final class Clocks {
  static boolean matches(JSONObject rule, JSONObject record) {
    for (String key : new String[] {"kind", "service", "location", "category", "priority", "item"})
      if (rule.has(key) && !rule.getString(key).equals(record.optString(key))) return false;
    return true;
  }

  static JSONObject policy(JSONObject cfg, JSONObject record) {
    for (Object value : cfg.getJSONArray("rules")) {
      var rule = (JSONObject) value;
      if (!matches(rule, record)) continue;
      check(rule.getInt("first") > 0 && rule.getInt("finish") > 0, "Invalid targets");
      return obj(
          "rule",
          copy(rule),
          "calendar",
          cfg.getJSONObject("calendars").getJSONObject(rule.getString("calendar")),
          "thresholds",
          cfg.getJSONArray("thresholds"),
          "first",
          0,
          "finish",
          0,
          "paused",
          0);
    }
    throw new Fault(422, "Missing SLA fallback");
  }

  // Walk local shift start dates, converting each boundary separately for DST.
  static long shift(JSONObject cal, Instant from, Instant until, long target) {
    boolean deadline = until == null;
    if (cal.optBoolean("all"))
      return deadline
          ? from.plusSeconds(target).getEpochSecond()
          : Math.max(0, until.getEpochSecond() - from.getEpochSecond());
    ZoneId zone = ZoneId.of(cal.getString("zone"));
    LocalTime opens = LocalTime.parse(cal.getString("opens")),
        closes = LocalTime.parse(cal.getString("closes"));
    LocalDate day = from.atZone(zone).toLocalDate().minusDays(1);
    long elapsed = 0;
    for (int n = 0; n < 36600; n++, day = day.plusDays(1)) {
      if (!deadline && !day.atStartOfDay(zone).toInstant().isBefore(until)) return elapsed;
      if (!contains(cal.getJSONArray("days"), day.getDayOfWeek().getValue())
          || contains(cal.optJSONArray("holidays"), day.toString())) continue;
      Instant start = day.atTime(opens).atZone(zone).toInstant();
      Instant end =
          (closes.isAfter(opens) ? day : day.plusDays(1)).atTime(closes).atZone(zone).toInstant();
      if (start.isBefore(from)) start = from;
      if (!deadline && end.isAfter(until)) end = until;
      long seconds = Math.max(0, end.getEpochSecond() - start.getEpochSecond());
      if (deadline && seconds > 0 && elapsed + seconds >= target)
        return start.getEpochSecond() + target - elapsed;
      elapsed += seconds;
    }
    throw new Fault(422, "Check calendar coverage");
  }

  static void start(JSONObject clock, Instant at) {
    clock.put("asOf", at.toString());
    for (String name : new String[] {"first", "finish"}) {
      int minutes = clock.getJSONObject("rule").getInt(name);
      clock.put(
          name + "Due",
          Instant.ofEpochSecond(shift(clock.getJSONObject("calendar"), at, null, minutes * 60L))
              .toString());
    }
  }

  static void advance(JSONObject clock, Instant now) {
    JSONObject cal = clock.getJSONObject("calendar");
    var last = time(clock.getString("asOf"));
    if (now.isBefore(last)) return;
    long delta = shift(cal, last, now, 0);
    for (String name : new String[] {"first", "finish"}) {
      if (clock.has(name + "At")) continue;
      if (name.equals("finish") && clock.optBoolean("waiting")) {
        clock.put("paused", clock.getLong("paused") + delta);
        clock.put("finishDue", due(clock, now).toString());
      } else clock.put(name, clock.getLong(name) + delta);
    }
    clock.put("asOf", now.toString());
  }

  static Instant due(JSONObject clock, Instant now) {
    long remaining = clock.getJSONObject("rule").getLong("finish") * 60 - clock.getLong("finish");
    if (remaining <= 0) return time(clock.getString("finishDue"));
    return Instant.ofEpochSecond(shift(clock.getJSONObject("calendar"), now, null, remaining));
  }

  static void reopen(JSONObject clock, Instant now) {
    clock.remove("finishAt");
    clock.put("asOf", now.toString()).put("finishDue", due(clock, now).toString());
  }
}
