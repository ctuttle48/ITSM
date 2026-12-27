import {
  state,
  ref,
  effect,
  monthTitle,
  load,
  Wait,
  api,
  session,
  has,
  date,
  recordLink,
  Dialog,
  Table,
  Form,
  field,
  choice,
} from "./base";
import { Status, Segments } from "./flow";

const terminal = ["Closed", "Rejected", "Canceled"];
const live = (r) => !terminal.includes(r.state);
const blocked = (r) => live(r) && r.conflicts.length > 0;
const dayNames = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"];
export function localDay(instant) {
  const parts = Object.fromEntries(
    new Intl.DateTimeFormat("en-US", {
      timeZone: session.zone,
      year: "numeric",
      month: "2-digit",
      day: "2-digit",
    })
      .formatToParts(new Date(instant))
      .map((x) => [x.type, x.value]),
  );
  return [parts.year, parts.month, parts.day].join("-");
}
const timeOf = (stamp) =>
  new Intl.DateTimeFormat("en-US", { timeZone: session.zone, hour: "numeric", minute: "2-digit" }).format(
    new Date(stamp),
  );
function shift(month, n) {
  const dt = new Date(month + "-01T00:00:00Z");
  dt.setUTCMonth(dt.getUTCMonth() + n);
  return dt.toISOString().slice(0, 7);
}
const slotLabels = { maintenance: "Maintenance", freezes: "Freeze", blackouts: "Blackout" };
const riskColor = (r) => (r.type === "Emergency" ? "high" : r.risk?.toLowerCase() || "low");
function Chips({ items, caption, value, update }) {
  return (
    <select aria-label={caption} value={value} onChange={(e) => update(e.target.value)}>
      <option value="">{caption}</option>
      {[...new Set(items)].sort().map((k) => (
        <option key={k}>{k}</option>
      ))}
    </select>
  );
}
function Summary({ row: r }) {
  return (
    <div className="change-name">
      <a href={"#record/" + r.id}>{r.title}</a>
      <small>
        {r.id} · {r.service} · {r.type}
      </small>
    </div>
  );
}
function Register({ rows, decide, seats, calendar = false }) {
  const [page, pick] = state(0);
  const current = Math.min(page, Math.max(0, Math.ceil(rows.length / 12) - 1));
  return (
    <>
      <Table
        rows={rows.slice(current * 12, current * 12 + 12)}
        columns={{
          Change: (r) => <Summary row={r} />,
          "Planned window": (r) => (
            <div className="window-time">
              {date(r.window.start)}
              <small>until {date(r.window.end)}</small>
            </div>
          ),
          Risk: (r) => <span className={"risk " + riskColor(r)}>{r.risk}</span>,
          [calendar ? "Asset" : "Owner"]: (r) => (calendar ? recordLink(r.window.asset) : r.owner || r.team),
          Status: (r) => (
            <>
              <Status value={r.state} />
              {r.outcome && <small>{r.outcome}</small>}
              {r.approval && (
                <small>
                  {r.approval.votes} of {r.approval.required} votes
                </small>
              )}
            </>
          ),
          Review: (r) => (
            <div className="change-review">
              {blocked(r) && (
                <span className="flag">{r.exception ? "Exception recorded" : r.conflicts.join(" · ")}</span>
              )}
              {seats.has(r.id) ? (
                <button className="plain" onClick={() => decide(r)}>
                  Decide
                </button>
              ) : (
                <a className="link" href={"#record/" + r.id}>
                  Open →
                </a>
              )}
            </div>
          ),
        }}
      />
      {rows.length > 12 && (
        <div className="pager">
          <button disabled={!current} onClick={() => pick(current - 1)}>
            ← Previous
          </button>
          <span>
            {current * 12 + 1}–{Math.min((current + 1) * 12, rows.length)} of {rows.length}
          </span>
          <button disabled={(current + 1) * 12 >= rows.length} onClick={() => pick(current + 1)}>
            Next →
          </button>
        </div>
      )}
    </>
  );
}
export function ChangePlan({ r, reviewing = false }) {
  if (!r.it || r.kind !== "CHG") return null;
  const b = r.data;
  const facts = [
    ["Affected asset", recordLink(b.asset)],
    ["Implementer", b.implementer],
    ["Validator", b.validator],
    ["Business impact", b.impact],
    ["Test evidence", b.test],
    ["Success criteria", b.success],
    ["Implementation steps", b.steps],
    ["Rollback plan", b.rollback],
    ["Exception", b.exception],
    ["Implementation result", b.result],
    ["Validation", b.validation],
    ["Failure", b.failure],
    ["Rollback evidence", b.rollbackEvidence],
    ["Retrospective", b.retrospective],
  ];
  return (
    <section className="change-plan">
      <div className="row-title">
        <h3>Change plan</h3>
        {!reviewing && (
          <span className={"risk " + riskColor(b)}>
            {b.type} · {b.risk} risk
          </span>
        )}
      </div>
      {!reviewing && (
        <p>
          {date(b.start)} – {date(b.end)} · {session.zone}
        </p>
      )}
      {!reviewing && r.approval && (
        <p>
          {r.approval.votes} of {r.approval.required} approvals · Due {date(r.approval.deadline)}
        </p>
      )}
      <dl>
        {facts
          .filter(([, v]) => v)
          .map(([name, value]) => (
            <div key={name}>
              <dt>{name}</dt>
              <dd>{value}</dd>
            </div>
          ))}
      </dl>
    </section>
  );
}
function Review({ row: r, seats, close, refresh }) {
  const mine = seats.get(r.id);
  const plan = load("records/" + r.id);
  return (
    <Dialog title={"Decision · " + r.id} close={close}>
      <h3>{r.title}</h3>
      <p>
        {r.risk} risk · {r.service} · {r.type}
      </p>
      <p>
        {date(r.window.start)} – {date(r.window.end)}
      </p>
      <p>
        {r.approval.votes} of {r.approval.required} approvals · Due {date(r.approval.deadline)}
      </p>
      {blocked(r) && <p role="alert">{r.conflicts.join(" · ")}</p>}
      <a className="link" href={"#record/" + r.id}>
        Open full change record →
      </a>
      {!plan?.id ? (
        <Wait data={plan} />
      ) : plan.version !== r.version ? (
        <p role="alert">
          This change has been updated. <button onClick={refresh}>Reload changes</button>
        </p>
      ) : (
        <>
          <ChangePlan r={plan} reviewing />
          <Form
            fields={[
              choice(
                "voter",
                "Approval seat",
                mine.map((x) => x.voter),
                mine[0].voter,
              ),
              choice("decision", "Decision", ["Approve", "Return", "Reject"]),
              field("reason", "Decision reason", "textarea"),
            ]}
            submit="Record decision"
            onSave={async (o) => {
              await api("catalog/vote", {
                ...o,
                record: r.id,
                stage: mine.find((x) => x.voter === o.voter).stage,
              });
              close();
              refresh();
            }}
          />
        </>
      )}
    </Dialog>
  );
}
function MonthGrid({ rows, windows, register }) {
  const today = localDay(Date.now()),
    [month, setMonth] = state(today.slice(0, 7)),
    [day, select] = state(null),
    [display, switchTo] = state("month");
  const agenda = ref(null);
  effect(() => {
    if (day) agenda.current?.scrollIntoView({ block: "nearest" });
  }, [day]);
  const monthStart = new Date(month + "-01T00:00:00Z"),
    offset = monthStart.getUTCDay();
  const last = new Date(shift(month, 1) + "-01T00:00:00Z");
  last.setUTCDate(0);
  const days = Array.from({ length: Math.ceil((offset + last.getUTCDate()) / 7) * 7 }, (_, i) =>
    new Date(+monthStart + (i - offset) * 86400000).toISOString().slice(0, 10),
  );
  const events = [...windows.map((x) => ({ ...x, window: x, slot: true })), ...rows].map((r) => ({
    ...r,
    from: localDay(r.window.start),
    until: localDay(+new Date(r.window.end) - 1),
  }));
  const hits = (a, b = a) => events.filter((r) => r.from <= b && r.until >= a);
  const inMonth = hits(month + "-01", last.toISOString().slice(0, 10));
  const chosen = day ? hits(day) : inMonth;
  function move(m) {
    setMonth(m);
    select(null);
  }
  return (
    <div className="month-section">
      <div className="row-title calendar-heading">
        <div className="calendar-nav">
          <button aria-label="Previous month" onClick={() => move(shift(month, -1))}>
            ‹
          </button>
          <h2 aria-live="polite">{monthTitle(month)}</h2>
          <button aria-label="Next month" onClick={() => move(shift(month, 1))}>
            ›
          </button>
          <button
            onClick={() => {
              move(today.slice(0, 7));
              select(today);
            }}
          >
            Today
          </button>
        </div>
        <Segments
          label="Calendar display"
          value={display}
          onPick={(v) => {
            switchTo(v);
            select(null);
          }}
          options={[
            ["month", "Month"],
            ["agenda", "Agenda"],
          ]}
        />
      </div>
      <div className="calendar-key">
        <span className="risk low">Low</span>
        <span className="risk medium">Medium</span>
        <span className="risk high">High / emergency</span>
        <span>▧ Restricted window</span>
        <span>
          {session.zone} · {inMonth.filter((x) => !x.slot).length} changes
        </span>
      </div>
      {display === "month" && (
        <div className="month-grid" role="group" aria-label="Change dates">
          {dayNames.map((x) => (
            <strong key={x}>{x}</strong>
          ))}
          {days.map((d) => {
            const items = hits(d);
            return (
              <button
                key={d}
                aria-label={d + " · " + items.length + " events"}
                aria-pressed={d === day}
                aria-current={d === today ? "date" : undefined}
                className={
                  "day-cell" +
                  (d.startsWith(month) ? "" : " muted") +
                  (items.some((r) => r.slot && r.type !== "maintenance") ? " limited" : "")
                }
                onClick={() => {
                  if (!d.startsWith(month)) setMonth(d.slice(0, 7));
                  select(d === day ? null : d);
                }}
              >
                <span className="day-number">{Number(d.slice(-2))}</span>
                {items.length > 0 && <span className="mobile-count">{items.length}</span>}
                {items.slice(0, 2).map((r, i) => (
                  <span
                    key={i}
                    className={"cal-item " + (r.slot ? "fixed" : riskColor(r))}
                    title={r.slot ? r.name : r.id + " · " + r.title + " · " + r.state}
                  >
                    {r.slot
                      ? slotLabels[r.type] + " · " + r.name
                      : (blocked(r) ? "! " : "") +
                        (d === r.from ? timeOf(r.window.start) : "Cont.") +
                        " " +
                        r.title}
                  </span>
                ))}
                {items.length > 2 && <small>+{items.length - 2} more</small>}
              </button>
            );
          })}
        </div>
      )}
      <div className="row-title day-title" ref={agenda}>
        <h3 aria-live="polite">
          {day
            ? new Date(day + "T12:00:00Z").toLocaleDateString("en-US", {
                weekday: "long",
                month: "long",
                day: "numeric",
                timeZone: "UTC",
              })
            : "Monthly agenda"}
        </h3>
        {day && (
          <button className="link" onClick={() => select(null)}>
            Show full month
          </button>
        )}
      </div>
      {chosen
        .filter((r) => r.slot)
        .map((r, i) => (
          <p key={i} className="note">
            {slotLabels[r.type]} · {r.name} · {r.service || "All services"} · {date(r.start)} – {date(r.end)}
          </p>
        ))}
      {register(
        chosen.filter((r) => !r.slot),
        month + (day || ""),
      )}
    </div>
  );
}
export function Changes({ calendar = false, refresh }) {
  const result = load("calendar"),
    [filter, choose] = state("active"),
    [modal, decide] = state(null);
  const [query, typeSearch] = state(""),
    [service, setService] = state(""),
    [risk, setRisk] = state(""),
    [type, setType] = state(""),
    [status, setStatus] = state("");
  const [expanded, expand] = state(false);
  const applied = [query.trim(), service, risk, type, status].filter(Boolean).length;
  const decisions = load(has("approve") ? "catalog/approvals" : null);
  if (!result?.rows) return <Wait data={result} />;
  const seats = new Map();
  for (const seat of decisions?.rows || [])
    if (seat.kind === "CHG") {
      const valid = (seat) => (seat.type === "Emergency" ? has("emergency") : has("reviewer"));
      const row = result.rows.find((x) => x.id === seat.record && x.state === "Approval");
      if (row && valid(row)) seats.set(row.id, [...(seats.get(row.id) || []), seat]);
    }
  const data = result.rows;
  const groups = [
    ["active", "Open changes", live],
    ["review", "Awaiting approval", (r) => r.state === "Approval"],
    ["scheduled", "Scheduled", (r) => r.state === "Scheduled"],
    ["conflicts", "Conflicts", blocked],
    ["all", "All changes", () => true],
  ];
  const check = calendar ? () => true : groups.find((g) => g[0] === filter)[2];
  const filtered = data.filter(
    (r) =>
      check(r) &&
      (!service || r.service === service) &&
      (!type || r.type === type) &&
      (!risk || r.risk === risk) &&
      (!status || r.state === status) &&
      [r.id, r.title, r.service, r.window.asset, r.owner, r.team]
        .join(" ")
        .toLowerCase()
        .includes(query.trim().toLowerCase()),
  );
  const reset = () => {
    typeSearch("");
    setRisk("");
    setService("");
    setType("");
    setStatus("");
  };
  function register(rows, key) {
    return (
      <Register
        {...{ rows, decide, seats, calendar }}
        key={JSON.stringify([key, query, risk, service, type, status])}
      />
    );
  }
  return (
    <div className="studio">
      <div className="page-title">
        <div>
          <h1>{calendar ? "Change calendar" : "Change control"}</h1>
          <p className="fine">
            {calendar
              ? "Planned work, including proposed windows, in " + session.zone
              : "Review risks, approvals and upcoming work across your teams."}
          </p>
        </div>
        <div className="cluster">
          <a href={calendar ? "#changes" : "#calendar"} className="plain jump">
            {calendar ? "Change control" : "Change calendar"}
          </a>
          {session.user.modules.CHG && (
            <a className="primary jump" href="#create/CHG">
              + New change
            </a>
          )}
        </div>
      </div>
      {!calendar && (
        <div className="change-counts">
          {groups.map(([key, label, fn]) => (
            <button
              key={key}
              onClick={() => {
                choose(key);
                reset();
              }}
              aria-pressed={filter === key}
            >
              <span>{label}</span>
              <strong>{data.filter(fn).length}</strong>
            </button>
          ))}
        </div>
      )}
      <section className="surface">
        <button
          className="filters-toggle plain"
          aria-controls="change-filters"
          aria-expanded={expanded}
          onClick={() => expand(!expanded)}
        >
          {expanded ? "Hide filters" : "Search and filter"}
          {applied ? " · " + applied + " applied" : ""}
        </button>
        <div id="change-filters" className="change-filters">
          <input
            value={query}
            onChange={(e) => typeSearch(e.target.value)}
            placeholder="Search change, asset or owner"
            aria-label="Search changes"
            type="search"
          />
          <Chips
            caption="All services"
            items={data.map((r) => r.service)}
            value={service}
            update={setService}
          />
          <Chips caption="All types" items={data.map((r) => r.type)} value={type} update={setType} />
          <Chips caption="All risks" items={data.map((r) => r.risk)} value={risk} update={setRisk} />
          <Chips
            caption="All statuses"
            items={data.filter(check).map((r) => r.state)}
            value={status}
            update={setStatus}
          />
          <button className="link" onClick={reset}>
            Clear
          </button>
        </div>
        {calendar ? (
          <MonthGrid
            rows={filtered}
            windows={result.windows.filter((w) => !service || !w.service || w.service === service)}
            register={register}
          />
        ) : (
          <>
            <div className="row-title register-title">
              <h2>
                {groups.find((g) => g[0] === filter)[1]} · {filtered.length}
              </h2>
              <small>Conflicts · {result.policy === "Block" ? "Block scheduling" : "Warn only"}</small>
            </div>
            {register(filter === "all" ? [...filtered].reverse() : filtered, filter)}
            <div className="row-title register-title">
              <a href="#flows/CHG" className="link">
                Change process flow →
              </a>
              <span className="fine">{session.zone}</span>
            </div>
          </>
        )}
      </section>
      {modal && <Review row={modal} seats={seats} close={() => decide(null)} refresh={refresh} />}
    </div>
  );
}
