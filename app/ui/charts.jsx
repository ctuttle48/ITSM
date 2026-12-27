import { state, date, Button, Dialog, api, reportSource, has, cards, Table } from "./base";
import { Segments } from "./flow";

const colors = ["#007782", "#475ab0", "#ae5c18", "#8e477b", "#416980", "#287948", "#69648c"];
const fmt = (n) => Number(n).toLocaleString(undefined, { maximumFractionDigits: 1 });
const stamp = (s) =>
  new Date(s + "-01T00:00:00Z").toLocaleDateString("en-US", {
    month: "short",
    year: "numeric",
    timeZone: "UTC",
  });
function monthList(months) {
  if (!months.length) return [];
  const sorted = months.slice().sort(),
    list = [],
    d = new Date(sorted[0] + "-01T00:00:00Z");
  while (d.toISOString().slice(0, 7) <= sorted.at(-1)) {
    list.push(d.toISOString().slice(0, 7));
    d.setUTCMonth(d.getUTCMonth() + 1);
  }
  return list;
}
const formatValue = (n, unit) => (Number.isFinite(n) ? fmt(n) + unit : "No data");
function ChartKind({ value, onPick }) {
  return (
    <Segments
      label="Chart type"
      options={[
        ["Line", "Line"],
        ["Bars", "Bars"],
      ]}
      value={value}
      onPick={onPick}
    />
  );
}
// SVG marks and the accessible data table share the same observations and drill-down.
function Plot({ title, labels, series, type = "Line", unit = "", target, pick }) {
  const [hover, focus] = state(null);
  const points = series.flatMap((a) => a.values).filter(Number.isFinite);
  if (!points.length) return <div className="empty">No data for this selection.</div>;
  const bars = type === "Bars",
    W = Math.max(680, labels.length * 78 + 106),
    H = 246,
    x0 = 52,
    top = 25,
    base = 207;
  const hi = Math.max(...points, target || 0, 1),
    step =
      unit === "%"
        ? 25
        : [
            1, 2, 3, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, 50, 60, 75, 100, 150, 200, 250, 300, 500, 1000,
            2000,
          ].find((x) => x * 4 >= hi) || Math.ceil(hi / 4);
  const max = step * 4,
    y = (n) => base - (n / max) * (base - top),
    dx = (W - x0 - 15) / labels.length,
    x = (i) => x0 + dx * (i + 0.5);
  const bw = Math.min(54, (dx * 0.7) / series.length);
  function select(i, j) {
    if (pick && Number.isFinite(series[j].values[i])) pick(i, j);
  }
  function mark(i, j, n) {
    const color = colors[j % colors.length];
    const center = bars ? x(i) + bw * (j - (series.length - 1) / 2) : x(i);
    const show = hover?.i === i && hover.j === j;
    const label = [labels[i], series[j].name, formatValue(n, unit)].join(" · ");
    return (
      <g
        key={j + "-" + i}
        className={pick ? "plot-mark" : "plot-value"}
        role={pick ? "button" : "img"}
        aria-label={label}
        tabIndex={pick ? 0 : undefined}
        onMouseEnter={() => focus({ i, j })}
        onMouseLeave={() => focus(null)}
        onFocus={() => focus({ i, j })}
        onBlur={() => focus(null)}
        onClick={() => select(i, j)}
        onKeyDown={(e) => {
          if (pick && ["Enter", " "].includes(e.key)) {
            e.preventDefault();
            select(i, j);
          }
        }}
      >
        <title>{label}</title>
        {bars ? (
          <rect
            x={center - bw * 0.45}
            width={bw * 0.9}
            height={Math.max(1, base - y(n))}
            y={y(n)}
            rx="4"
            fill={color}
            opacity={show ? 0.8 : 1}
          />
        ) : (
          <>
            <circle cx={center} cy={y(n)} r={show ? 8 : 5} fill="white" stroke={color} strokeWidth="3" />
            <circle cx={center} cy={y(n)} r="12" fill="transparent" />
          </>
        )}
        {(series.length === 1 || show) && (
          <text x={center} y={y(n) - 12} textAnchor="middle" className="plot-label">
            {formatValue(n, unit)}
          </text>
        )}
      </g>
    );
  }
  return (
    <div className="plot-wrapper">
      <div className="key-line">
        {series.map((s, j) => (
          <span key={s.name} style={{ "--series": colors[j % colors.length] }}>
            {s.name}
          </span>
        ))}
        {Number.isFinite(target) && (
          <span className="reference">
            Target {fmt(target)}
            {unit}
          </span>
        )}
      </div>
      <div className="plot-scroll" tabIndex="0" aria-label={title}>
        <svg
          className="plot"
          width={W}
          height={H}
          viewBox={"0 0 " + W + " " + H}
          style={{ minWidth: Math.min(W, Math.max(400, labels.length * 59 + 72)) }}
          aria-label={title}
          role="group"
        >
          {[0, 1, 2, 3, 4].map((j) => (
            <g key={j}>
              <line
                x1={x0}
                x2={W - 15}
                y1={y(step * j)}
                y2={y(step * j)}
                stroke="#dce6e9"
                strokeDasharray={j ? "4 4" : ""}
              />
              <text x={x0 - 9} y={y(step * j) + 4} textAnchor="end">
                {fmt(step * j)}
                {unit}
              </text>
            </g>
          ))}
          {Number.isFinite(target) && (
            <line
              x1={x0}
              x2={W - 15}
              y1={y(target)}
              y2={y(target)}
              stroke="#94632a"
              strokeDasharray="6 4"
              strokeWidth="1.8"
            />
          )}
          {labels.map((label, i) => (
            <text key={label} x={x(i)} y={base + 25} textAnchor="middle">
              {label}
            </text>
          ))}
          {!bars &&
            series.map((s, j) => (
              <path
                key={s.name}
                stroke={colors[j % colors.length]}
                fill="none"
                strokeWidth="3.2"
                strokeLinejoin="round"
                strokeDasharray={j === 1 ? "8 4" : undefined}
                d={s.values
                  .map((n, i) =>
                    Number.isFinite(n)
                      ? (Number.isFinite(s.values[i - 1]) ? "L" : "M") + x(i) + " " + y(n)
                      : "",
                  )
                  .join(" ")}
              />
            ))}
          {series.map((s, j) => s.values.map((n, i) => (Number.isFinite(n) ? mark(i, j, n) : null)))}
        </svg>
      </div>
    </div>
  );
}
function Horizontal({ rows, onClick }) {
  const max = Math.max(...rows.map((r) => r.value).filter(Number.isFinite), 1);
  return (
    <div className="h-bars">
      {rows.map((row, i) => {
        const body = (
          <>
            <span>{row.label}</span>
            <span>
              <i
                style={{
                  width: Number.isFinite(row.value) ? (100 * row.value) / max + "%" : 0,
                  background: colors[i % colors.length],
                }}
              />
            </span>
            <strong>{formatValue(row.value, "")}</strong>
          </>
        );
        return onClick ? (
          <button key={row.label} onClick={() => onClick(row)}>
            {body}
          </button>
        ) : (
          <div key={row.label}>{body}</div>
        );
      })}
    </div>
  );
}
export function Sources({ ids, close }) {
  const [p, page] = state(0);
  return (
    <Dialog title={"Source records · " + ids.length} close={close}>
      {ids.length ? (
        <>
            {has("agent") && <p>Open a record to inspect its details.</p>}
            <div className="record-links">{ids.slice(p * 20, p * 20 + 20).map(reportSource)}</div>
          {ids.length > 20 && (
            <div className="pager">
              <button disabled={!p} onClick={() => page(p - 1)}>
                ← Previous
              </button>
              <span>
                {p + 1} / {Math.ceil(ids.length / 20)}
              </span>
              <button disabled={(p + 1) * 20 >= ids.length} onClick={() => page(p + 1)}>
                Next →
              </button>
            </div>
          )}
          <Button onClick={() => api("reports/drill", { ids }, null, "source-records.csv")}>
            Export these records
          </Button>
        </>
      ) : (
        <p>No matching records.</p>
      )}
    </Dialog>
  );
}
export function ReportCharts({ data, show }) {
  const [type, set] = state("Line");
  const labels = monthList(data.trend.map((x) => x.month));
  const kinds = [...new Set(data.trend.map((r) => r.kind))];
  const [choice, pick] = state("");
  const single = kinds.length === 1 ? kinds[0] : kinds.includes(choice) ? choice : "";
  const list = single ? [single] : kinds;
  const sums = labels.map((m) => data.trend.filter((r) => r.month === m && list.includes(r.kind)));
  const status = data.states
    .map((s) => ({ label: s.state, value: s.n, ids: s.ids }))
    .sort((a, b) => b.value - a.value);
  const series = list.map((k) => ({ name: cards[k] + " opened", kind: k, label: "Opened" }));
  if (single && ["INC", "REQ", "CHG"].includes(single))
    series.push({ name: cards[single] + " completed", kind: single, label: "Completed" });
  for (const s of series) {
    s.points = sums.map((items) => items.find((x) => x.kind === s.kind && x.label === s.label));
    s.values = s.points.map((r) => r?.n || 0);
  }
  return (
    <div className="chart-pair">
      <article>
        <div className="row-title">
          <h2>Monthly activity</h2>
          <ChartKind value={type} onPick={set} />
        </div>
        {kinds.length > 1 && (
          <select
            className="series-select"
            value={choice}
            aria-label="Activity series"
            onChange={(e) => pick(e.target.value)}
          >
            <option value="">All modules · opened</option>
            {kinds.map((k) => (
              <option value={k} key={k}>
                {cards[k]}
              </option>
            ))}
          </select>
        )}
        <Plot
          title="Work by month"
          series={series}
          labels={labels.map(stamp)}
          type={type}
          pick={(i, j) => show(series[j].points[i]?.ids || [])}
        />
      </article>
      <article>
        <div className="row-title">
          <h2>Current status</h2>
          <strong>{status.reduce((s, r) => s + r.value, 0).toLocaleString()} records</strong>
        </div>
        <p className="fine">Work opened in the selected period</p>
        {status.length ? (
          <Horizontal rows={status} onClick={(r) => show(r.ids)} />
        ) : (
          <p>No matching records.</p>
        )}
      </article>
    </div>
  );
}
export function KpiGraph({ rows, show, kind }) {
  const [measure, select] = state(""),
    [type, set] = state("Line"),
    [span, range] = state(3);
  const metricKey = (row) => row.kind + "-" + row.metric;
  const r =
    rows.find((row) => metricKey(row) === measure) || rows.find((row) => row.kind === kind) || rows[0];
  if (!r) return null;
  const items = r.months.slice(-span);
  return (
    <div className="surface">
      <div className="row-title">
        <h2>Performance trend</h2>
        <div className="cluster">
          <select
            className="series-select"
            value={metricKey(r)}
            aria-label="KPI"
            onChange={(e) => select(e.target.value)}
          >
            {rows.map((r) => (
              <option key={metricKey(r)} value={metricKey(r)}>
                {r.label}
              </option>
            ))}
          </select>
          <select
            className="series-select"
            value={span}
            aria-label="Trend period"
            onChange={(e) => range(Number(e.target.value))}
          >
            {[3, 6, 12].map((n) => (
              <option key={n} value={n}>
                {n} months
              </option>
            ))}
          </select>
          <ChartKind value={type} onPick={set} />
        </div>
      </div>
      <Plot
        title={r.label}
        labels={items.map((m) => stamp(m.month))}
        target={r.target}
        unit={r.metric === "restore" ? "" : "%"}
        series={[{ name: r.label, values: items.map((m) => m.value) }]}
        type={type}
        pick={(i) => show({ ...items[i], label: r.label })}
      />
    </div>
  );
}
export function CustomChart({ result }) {
  const groups = result.groups;
  if (result.options.chart === "Line") {
    const keys = monthList(Object.keys(groups));
    return (
      <Plot
        title={result.aggregate}
        labels={keys.map(stamp)}
        series={[
          {
            name: result.aggregate,
            values: keys.map((k) => groups[k] ?? (result.aggregate === "Mean completion minutes" ? null : 0)),
          },
        ]}
      />
    );
  }
  if (result.options.chart === "Bars")
    return (
      <Horizontal
        rows={Object.entries(groups)
          .sort(([a], [b]) => a.localeCompare(b))
          .map(([label, value]) => ({ label, value }))}
      />
    );
  return null;
}
