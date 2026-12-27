import { KpiGraph, CustomChart } from "./charts";
import { Workflows } from "./flow";
import {
  api,
  load,
  Wait,
  Dialog,
  state,
  effect,
  session,
  has,
  date,
  go,
  Form,
  field,
  choice,
  Button,
  Table,
  reportSource,
  cards,
} from "./base";
function Chart({ r, show }) {
  const max = Math.max(...r.months.map((m) => Number(m.value) || 0), 1);
  return (
    <div className="spark">
      {r.months.map((m) => (
        <button
          key={m.month}
          aria-label={m.month + " " + m.value}
          title={m.month + " · " + m.value}
          onClick={() => show({ ...m, label: r.label })}
        >
          <span style={{ height: m.value === "No data" ? 0 : Math.max(5, (100 * m.value) / max) + "%" }} />
        </button>
      ))}
    </div>
  );
}
export function currentMonth() {
  const parts = new Intl.DateTimeFormat("en-US", {
    year: "numeric", month: "2-digit", timeZone: session.zone,
  }).formatToParts(new Date());
  return ["year", "month"].map((key) => parts.find((p) => p.type === key).value).join("-");
}

export function ReportMonth({ value, onChange, label = "Reporting month" }) {
  const current = currentMonth();
  function shift(offset) {
    const date = new Date(value + "-01T00:00:00Z");
    date.setUTCMonth(date.getUTCMonth() + offset);
    onChange(date.toISOString().slice(0, 7));
  }
  return (
    <div className="report-month">
      <button type="button" className="plain" aria-label="Previous month" onClick={() => shift(-1)}>←</button>
      <label>{label}
        <input type="month" max={current} value={value} onChange={(e) => {
          if (e.target.validity.valid && /^\d{4}-\d{2}$/.test(e.target.value)) onChange(e.target.value);
        }} />
      </label>
      <button type="button" className="plain" aria-label="Next month" disabled={value >= current}
        onClick={() => shift(1)}>→</button>
      <button type="button" className="plain" disabled={value === current}
        onClick={() => onChange(current)}>This month</button>
    </div>
  );
}

export function Executive() {
  const [q, set] = state(() => ({ period: "month", month: currentMonth() })),
    [kind, setKind] = state("INC"),
    [filters, filter] = state({}),
    [detail, show] = state(null);
  const query = new URLSearchParams({ period: q.period });
  if (q.month) query.set("month", q.month);
  if (Object.keys(filters).length) {
    query.set("kind", kind);
    for (const [key, value] of Object.entries(filters)) query.set(key, value);
  }
  // Keep the controls mounted while loading, but only show results matching the current filters.
  const request = "executive?" + query;
  const [last, display] = state(null);
  effect(() => {
    let live = true;
    api(request)
      .then((data) => {
        if (live) display({ request, ...data });
      })
      .catch((e) => {
        if (live)
          display((prior) => ({
            request,
            options: prior?.options,
            endMonth: prior?.endMonth,
            error: e.message,
          }));
      });
    return () => {
      live = false;
    };
  }, [request]);
  const x = last?.request === request ? last : null;
  function applyFilters(next) {
    show(null);
    filter(next);
  }
  return (
    <div className="studio">
      <div className="page-title">
        <h1>Executive dashboard</h1>
        <div className="cluster">
          <ReportMonth label="Through month" value={q.month} onChange={(month) => {
            set({ ...q, month });
            show(null);
          }} />
          <label>
            Period
            <select
              value={q.period}
              onChange={(e) => {
                show(null);
                set({ ...q, period: e.target.value });
              }}
            >
              <option value="month">Monthly</option>
              <option value="quarter">Three months</option>
            </select>
          </label>
        </div>
      </div>
      {last?.options && (
        <Workflows
          key={kind}
          rows={x?.workflows}
          startMonth={x?.startMonth}
          endMonth={x?.endMonth}
          kind={kind}
          onKind={(k) => {
            if (k !== kind) {
              setKind(k);
              applyFilters({});
            }
          }}
          options={last.options}
          filters={filters}
          onFilter={applyFilters}
        />
      )}
      <KpiGraph key={"graph-" + kind} rows={x?.rows || []} kind={kind} show={show} />
      {!x?.rows ? (
        <Wait data={x} />
      ) : (
        <>
          <section className="surface">
            <h2>Key performance indicators</h2>
            <Table
              rows={x.rows}
              columns={{
                Measure: (r) => r.label + (r.direction === "low" ? " ↓" : " ↑"),
                Value: "current",
                Change: "delta",
                Limit: "minimum",
                Target: "target",
                Status: (r) => (
                  <span
                    className={
                      "wf-status " +
                      ({ "Target met": "done", "Minimum only": "wait", "Below minimum": "stop" }[r.status] ||
                        "")
                    }
                  >
                    {r.status}
                  </span>
                ),
                "12 months": (r) => <Chart r={r} show={show} />,
              }}
            />
            {detail && (
              <Dialog close={() => show(null)} title={detail.label + " · " + detail.month}>
                <p>
                  {detail.value} · {detail.status} · {detail.members.length} records
                </p>
                <Table
                  rows={detail.members}
                  columns={{ Source: (m) => reportSource(m.id), Contribution: "value" }}
                />
              </Dialog>
            )}
            <details>
              <summary>Accessible monthly values</summary>
              <Table
                rows={x.rows.flatMap((r) => r.months.map((m) => ({ ...m, label: r.label })))}
                columns={{
                  Measure: "label",
                  Month: "month",
                  Value: "value",
                  Status: "status",
                  Source: (m) => <Button onClick={() => show(m)}>View</Button>,
                }}
              />
            </details>
          </section>
        </>
      )}
    </div>
  );
}
export function Metrics({ filters, show }) {
  const x = load("metrics?" + new URLSearchParams(filters));
  return (
    <details>
      <summary>Operational measures</summary>
      {x?.rows ? (
        <Table
          rows={x.rows}
          columns={{
            Module: (r) => cards[r.kind],
            Measure: "metric",
            Count: (r) => <Button onClick={() => show(r.ids)}>{r.n} · Show</Button>,
          }}
        />
      ) : (
        <Wait data={x} />
      )}
    </details>
  );
}
export function Download({ id }) {
  return (
    <Button onClick={() => api("reports/download/" + id, null, null, "report.csv")}>Download snapshot</Button>
  );
}
export function Reports({ refresh }) {
  const x = load("reports/summary"),
    [initial, set] = state({}),
    [result, show] = state(),
    [linear, line] = state(false);
  if (!x?.runs) return <Wait data={x} />;
  return (
    <section className="panel box">
      <h1>Custom reports</h1>
      <details open>
        <summary>Preview or save a report</summary>
        <Form
          key={JSON.stringify(initial)}
          initial={initial}
          onChange={(o) => line(o.chart === "Line")}
          fields={[
            field("name", "Report name"),
            { ...choice("kind", "Module", Object.keys(session.user.modules)), required: false },
            field("service", "Service filter", "text", false),
            field("team", "Team filter", "text", false),
            field("department", "Requester department", "text", false),
            { ...choice("priority", "Priority filter", ["P1", "P2", "P3", "P4"]), required: false },
            !linear &&
              choice("group", "Group by", ["state", "kind", "priority", "team", "service", "month"], "state"),
            choice(
              "aggregate",
              "Measure",
              ["Records", "Distinct owners", "Mean completion minutes"],
              "Records",
            ),
            choice("chart", "Display", ["Table", "Bars", { id: "Line", name: "Line by month" }], "Table"),
            choice("output", "CSV content", ["Detail", "Summary"], "Detail"),
            { ...field("columns", "Columns", "json"), value: ["id", "title", "state", "team", "created"] },
            field("sharedWith", "Share definition with group", "text", false),
            { ...choice("frequency", "Schedule", ["monthly", "quarterly"]), required: false },
            { ...field("day", "Run day (1–28)", "number"), value: 1 },
            { ...field("time", "Run time", "time"), value: "08:00" },
            { ...field("zone", "Time zone"), value: session.zone },
            { ...field("recipients", "Recipient IDs", "json"), value: [session.user.id] },
            choice("operation", "Action", ["Preview", "Save new report"], "Preview"),
          ]}
          onSave={async (o) => {
            if (o.chart === "Line") o.group = "month";
            if (o.operation === "Preview") show({ options: o, ...(await api("reports/preview", o)) });
            else {
              await api("reports/save", o);
              refresh();
            }
          }}
        />
        {result && (
          <>
            <h3>Preview · {result.total} records</h3>
            <p>
              {date(result.from)} to {date(result.to)} (exclusive)
            </p>
            <CustomChart result={result} />
            <Table
              rows={Object.entries(result.groups).sort(([a], [b]) => a.localeCompare(b))}
              columns={{
                [result.group]: (r) => r[0],
                [result.aggregate]: (r) => r[1],
              }}
            />
            <Button onClick={() => api("reports/csv", result.options, null, "report.csv")}>Export CSV</Button>
          </>
        )}
      </details>
      <h2>Definitions</h2>
      <Table
        rows={x.definitions}
        columns={{
          Name: "name",
          Frequency: (r) => r.definition.frequency || "Manual",
          Clone: (r) => (
            <Button
              onClick={() => {
                line(r.definition.chart === "Line");
                set({ ...r.definition, name: r.name + " copy" });
              }}
            >
              Clone
            </Button>
          ),
          Schedule: (r) =>
            r.id && (
              <>
                <Button
                  onClick={async () => {
                    await api("reports/pause", { id: r.id });
                    refresh();
                  }}
                >
                  {r.paused ? "Resume" : "Pause"}
                </Button>
                {!r.paused && (
                  <Button
                    onClick={async () => {
                      await api("reports/run", { id: r.id });
                      refresh();
                    }}
                  >
                    Queue previous period
                  </Button>
                )}
              </>
            ),
        }}
      />
      <h2>My snapshots</h2>
      <Table
        rows={x.runs}
        columns={{
          From: (r) => date(r.period_start),
          Until: (r) => date(r.period_end),
          Rows: "total",
          Expires: (r) => date(r.expires),
          Download: (r) => <Download id={r.id} />,
        }}
      />
    </section>
  );
}
export function Data() {
  const [csv, set] = state(""),
    [preview, show] = state(),
    [status, message] = state();
  return (
    <section className="box panel">
      <h1>Data management</h1>
      <div className="tools">
        <Button onClick={() => api("data/template", {}, null, "template.csv")}>CSV template</Button>
        <Button onClick={() => api("data/export", {}, null, "workspace.csv")}>Export my scope</Button>
      </div>
      <label>
        Import CSV
        <input
          type="file"
          accept=".csv"
          onChange={async (e) => {
            set(await e.target.files[0].text());
            show(null);
            message(null);
          }}
        />
      </label>
      <Form
        fields={[{ ...field("mapping", "Map field keys to source headers", "json"), value: {} }]}
        submit="Dry run"
        onSave={async (o) => {
          show({ input: { ...o, csv }, ...(await api("data/import", { ...o, csv })) });
          message(null);
        }}
      />
      {preview && (
        <>
          <p>
            {preview.valid} valid rows · {preview.errors.length} errors
          </p>
          {preview.errors.length ? (
            <Table rows={preview.errors} columns={{ Row: "row", Error: "message" }} />
          ) : status ? (
            <p role="status">{status}</p>
          ) : (
            <Button
              onClick={async () => {
                const result = await api("data/import", { ...preview.input, apply: true });
                message(
                  result.applied
                    ? "Imported " + result.valid + " records"
                    : "Data changed. Repeat the preview.",
                );
              }}
            >
              Apply reviewed batch
            </Button>
          )}
        </>
      )}
      <details>
        <summary>Legal hold</summary>
        <Form
          fields={[
            field("id", "Record ID"),
            field("hold", "Keep data", "checkbox", false),
            field("reason", "Reason"),
          ]}
          onSave={(o) => api("data/hold", o)}
        />
      </details>
    </section>
  );
}
export function Health({ x }) {
  const [policy, set] = state(null),
    [result, message] = state(""),
    [preview, show] = state("");
  const rows = policy?.rows;
  const candidates = rows?.filter((row) => !row.previewOnly && row.eligible > row.held) ?? [];
  return (
    <>
      <details>
        <summary>Template and policy preview</summary>
        <Form
          fields={[
            field("template", "Template text (leave blank for SLA)", "textarea", false),
            choice("kind", "Module", ["INC", "REQ"], "INC"),
            choice("priority", "Priority", ["P1", "P2", "P3", "P4"], "P2"),
            field("service", "Service", "text", false),
          ]}
          submit="Preview"
          onSave={async (o) => show(JSON.stringify(await api("admin/preview", o), null, 2))}
        />
        <pre>{preview}</pre>
      </details>
      <details>
        <summary>Integration events</summary>
        <Table
          rows={x.events}
          columns={{
            At: (r) => date(r.at),
            Channel: "channel",
            Correlation: "event",
            Result: "outcome",
            Attempts: "attempts",
          }}
        />
      </details>
      <details>
        <summary>Data retention and backups</summary>
        <Button
          onClick={async () => {
            message("");
            set(await api("data/retention", {}));
          }}
        >
          Preview retention
        </Button>
        {result && <p role="status">{result}</p>}
        {rows && (
          <Table
            rows={rows}
            columns={{
              Class: "class",
              Candidates: "eligible",
              Held: "held",
              Mode: (r) =>
                r.previewOnly
                  ? "Review only"
                  : policy.permitted
                    ? "Approved"
                    : "Policy and permissions required",
            }}
          />
        )}
        {policy?.permitted && candidates.length > 0 && (
          <details>
            <summary>Apply approved retention</summary>
            <p>
              Permanent deletion for one selected class. Enter candidates minus held records to confirm. Back
              up the data first.
            </p>
            <Form
              key={JSON.stringify(policy)}
              fields={[
                choice(
                  "class",
                  "Record class",
                  candidates.map((row) => row.class),
                ),
                field("count", "Number to delete", "number"),
                field("reason", "Reason for deletion"),
              ]}
              submit="Permanently delete eligible data"
              onSave={async (values) => {
                const response = await api("data/retention", {
                  ...values,
                  apply: true,
                  version: policy.version,
                });
                set(null);
                message(
                  response.failed
                    ? "No records removed. Review the audit log."
                    : "Removed " +
                        response.rows.find((row) => row.class === values.class).removed +
                        " " +
                        values.class +
                        ".",
                );
              }}
            />
          </details>
        )}
        <Table
          rows={x.backups}
          columns={{ Backup: (r) => date(r.at), Result: "outcome", "Duration (ms)": "duration_ms" }}
        />
      </details>
    </>
  );
}
