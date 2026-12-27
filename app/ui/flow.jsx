import {
  api,
  load,
  Wait,
  state,
  session,
  monthTitle,
  date,
  Table,
  Button,
  Form,
  field,
  recordLink,
  reportSource,
  cards,
} from "./base";
import { ExecutiveFilters } from "./executive-filters";

// The three diagrams use exact persisted state names. Branches describe who can move work next.
const paths = {
  INC: {
    main: ["New", "Assigned", "In progress", "Resolved", "Closed"],
    branches: [
      [
        "Assigned / In progress",
        "On hold",
        "Resume previous stage",
        "The agent sets a review time. A reply resumes a wait for information.",
      ],
      [
        "Resolved",
        "Reopen",
        "In progress",
        "Report a recurrence before confirmation or during the allowed reopening window.",
      ],
      ["Active incident", "Canceled", null, "The requester or IT records a cancellation reason."],
    ],
    steps: {
      New: "The service desk routes the incident to a support group.",
      Assigned: "The assigned agent starts the investigation.",
      "In progress": "IT investigates, sends updates and records how service was restored.",
      Resolved: "The requester checks the fix. Confirm to close or report a recurrence.",
      Closed: "Work is complete. A follow-up can be linked if symptoms return.",
    },
  },
  REQ: {
    main: ["Draft", "Submitted", "Awaiting approval", "In fulfillment", "Fulfilled", "Closed"],
    branches: [
      [
        "Submitted",
        "No approval needed",
        "In fulfillment",
        "Items without a matching approval stage go directly to the delivery team.",
      ],
      [
        "Awaiting approval",
        "Clarification",
        "Resubmit",
        "The requester provides more details and the request returns for a decision.",
      ],
      ["Awaiting approval", "Rejected", null, "An approver records a reason. No fulfillment tasks start."],
      [
        "In fulfillment",
        "On hold",
        "In fulfillment",
        "IT sets a follow-up time. A requester reply can resume delivery.",
      ],
      [
        "Fulfilled",
        "Report an issue",
        "In fulfillment",
        "Delivery work resumes when the requester reports a problem.",
      ],
      ["Active request", "Canceled", null, "Any outstanding decisions and tasks are canceled."],
    ],
    steps: {
      Draft: "The requester can finish the form before submitting it.",
      Submitted: "The published catalog rules determine who must approve and which tasks will be required.",
      "Awaiting approval":
        "The manager or review group decides. The required votes must be met before delivery begins.",
      "In fulfillment": "Teams complete the required tasks and record evidence or assigned equipment.",
      Fulfilled: "The requester confirms delivery or reports a problem.",
      Closed: "Delivery is complete. Eligible requesters can rate the service.",
    },
  },
  CHG: {
    main: [
      "Draft",
      "Assessment",
      "Approval",
      "Approved",
      "Scheduled",
      "Implementing",
      "Validation",
      "Review",
      "Closed",
    ],
    branches: [
      [
        "Assessment",
        "Standard template",
        "Approved",
        "A matching active preapproval may replace a manual vote.",
      ],
      ["Approval", "Return", "Draft", "The author revises the plan before a new assessment."],
      ["Approval", "Rejected", null, "The required reviewers did not approve the change."],
      ["Scheduled", "Revise plan", "Assessment", "A material edit requires reassessment and a new decision."],
      [
        "Implementing / Validation",
        "Failed",
        "Review",
        "The team rolls back and records recovery evidence before review.",
      ],
      [
        "Before implementation",
        "Canceled",
        null,
        "The change is withdrawn and the cancellation is recorded.",
      ],
    ],
    steps: {
      Draft: "The change owner prepares the scope, test evidence and rollback plan.",
      Assessment: "IT checks the service impact, risks and proposed maintenance window.",
      Approval: "Authorized reviewers decide independently of the requester and implementer.",
      Approved: "The change owner checks for conflicting work and schedules an approved window.",
      Scheduled: "The implementer prepares to start in the planned window.",
      Implementing: "The implementer carries out the approved steps and supplies evidence.",
      Validation: "An independent validator checks the success criteria.",
      Review: "The change owner reviews the outcome and records follow-up actions.",
      Closed: "The review is complete. Closure can follow a successful deployment or rollback.",
    },
  },
};
export const workflows = Object.keys(paths);
export const stageTone = (s) =>
  ["Closed", "Resolved", "Fulfilled", "Approved"].includes(s)
    ? "done"
    : ["Failed", "Rejected", "Canceled"].includes(s)
      ? "stop"
      : ["Approval", "Awaiting approval", "On hold", "Clarification", "Assessment"].includes(s)
        ? "wait"
        : "active";
export function Status({ value }) {
  return <span className={"wf-status " + stageTone(value)}>{value}</span>;
}
export function TicketProgress(r) {
  const steps = paths[r.kind]?.main || [],
    at = steps.indexOf(r.state);
  return (
    <a
      className="ticket-progress"
      href={"#record/" + r.id}
      aria-label={r.id + " · " + r.state + " · View progress"}
    >
      <Status value={r.state} />
      {at >= 0 && (
        <span className="ticket-steps" aria-hidden="true">
          {steps.map((s, i) => (
            <i key={s} className={i < at ? "prior" : i === at ? "current" : ""} />
          ))}
        </span>
      )}
    </a>
  );
}
export function Segments({ label, options, value, onPick }) {
  return (
    <div role="group" aria-label={label} className="segments">
      {options.map(([key, text]) => (
        <button key={key} aria-pressed={value === key} onClick={() => onPick(key)}>
          {text}
        </button>
      ))}
    </div>
  );
}
export function Processes({ initial }) {
  const kind = workflows.includes(initial) ? initial : "INC",
    flow = paths[kind],
    [selected, pick] = state(flow.main[0]);
  return (
    <div className="studio">
      <div className="page-title">
        <h1>Process flows</h1>
        <div className="segments">
          {workflows.map((k) => (
            <a key={k} href={"#flows/" + k} aria-current={kind === k ? "page" : undefined}>
              {cards[k]}
            </a>
          ))}
        </div>
      </div>
      <section className="surface">
        <h2>{cards[kind]} lifecycle</h2>
        <p className="fine">Select a stage to see who acts next.</p>
        <ol className="process-line">
          {flow.main.map((s, i) => (
            <li key={s}>
              <button aria-pressed={selected === s} onClick={() => pick(s)}>
                <b>{i + 1}</b>
                {s}
              </button>
            </li>
          ))}
        </ol>
        <div className="stage-fact" aria-live="polite">
          <strong>{selected}</strong> {flow.steps[selected]}
        </div>
      </section>
      <section className="surface">
        <h2>Alternate paths</h2>
        <div className="branch-list">
          {flow.branches.map(([a, b, c, why]) => (
            <div className="process-branch" key={a + b}>
              <div>
                <span>{a}</span>
                <i aria-hidden="true">→</i>
                <strong>{b}</strong>
                {c && (
                  <>
                    <i aria-hidden="true">→</i>
                    <span>{c}</span>
                  </>
                )}
              </div>
              <p>{why}</p>
            </div>
          ))}
        </div>
      </section>
    </div>
  );
}
function pathFor(r) {
  const main = paths[r.kind].main;
  const index = main.indexOf(r.state);
  const visited = r.stages || [];
  let last = -1;
  for (const s of visited) if (main.includes(s.state)) last = main.indexOf(s.state);
  if (index >= 0) return { list: main, at: index };
  const list = main.slice();
  list.splice(last + 1, 0, r.state);
  if (["Rejected", "Canceled"].includes(r.state)) list.splice(last + 2);
  if (r.state === "On hold" && last >= 0) list.splice(last + 2, 0, main[last]);
  if (r.state === "Failed") list.splice(last + 2, Infinity, "Review", "Closed");
  if (r.state === "Clarification") list.splice(last + 2, 0, "Awaiting approval");
  return { list, at: last + 1 };
}
export function Journey({ r, compact = false }) {
  if (!paths[r.kind]) return null;
  const { list, at } = pathFor(r),
    seen = new Set((r.stages || []).map((x) => x.state));
  const step = paths[r.kind].steps[r.state] || paths[r.kind].branches.find((x) => x[1] === r.state)?.[3];
  return (
    <div className={"journey" + (compact ? " compact" : "")}>
      <div className="row-title">
        <h3>{cards[r.kind]} progress</h3>
        <a className="link" href={"#flows/" + r.kind}>
          Process flow →
        </a>
      </div>
      <ol className="journey-track" aria-label={cards[r.kind] + " progress"}>
        {list.map((s, i) => {
          const mark = i === at ? "current" : i > at ? "next" : seen.has(s) ? "past" : "skipped";
          return (
            <li key={s + i} className={mark} aria-current={i === at ? "step" : undefined}>
              <b aria-hidden="true">{mark === "past" ? "✓" : mark === "skipped" ? "–" : i + 1}</b>
              <span>
                <span className="sr-only">
                  {{ current: "Current stage", next: "Upcoming", past: "Reached", skipped: "Skipped" }[mark]}{" "}
                  ·{" "}
                </span>
                {s}
              </span>
            </li>
          );
        })}
      </ol>
      {step && <p className="step-help">{step}</p>}
      {r.stages?.length > 0 && (
        <details className="milestones">
          <summary>Stage history · {r.stages.length}</summary>
          <ol>
            {r.stages.map((e, i) => (
              <li key={i}>
                <strong>{e.state}</strong>
                <time dateTime={e.at}>{date(e.at)}</time>
              </li>
            ))}
          </ol>
        </details>
      )}
    </div>
  );
}
export function SharedChanges({ rows, fromTicket = false }) {
  return rows.length ? (
    rows.map((r) => (
      <article className="surface shared-change" key={r.ticket + r.id}>
        <div className="row-title">
          <strong>{r.id}</strong>
          <Status value={r.state} />
        </div>
        {!fromTicket && <p className="fine">Shared with {recordLink(r.ticket)}</p>}
        {r.window && (
          <p>
            Planned window · {date(r.window.start)} – {date(r.window.end)}
          </p>
        )}
        <Journey r={r} compact />
      </article>
    ))
  ) : (
    <div className="surface empty">
      <h3>No shared changes yet</h3>
      <p>
        When IT shares a change with your incident or request, its progress and scheduled window will appear
        here.
      </p>
      <a className="link" href="#flows/CHG">
        View the change process →
      </a>
    </div>
  );
}
export function MyChanges() {
  const result = load("progress");
  return result?.rows ? <SharedChanges rows={result.rows} /> : <Wait data={result} />;
}
export function ShareProgress({ r, apply }) {
  if (!r.it || r.kind !== "CHG") return null;
  return (
    <details>
      <summary>Requester updates · {r.publishedTo.length}</summary>
      <p>
        Share only the change ID, stages and scheduled window with people who can view the selected incident
        or request. Plans and notes stay internal.
      </p>
      {r.publishedTo.map((ticket) => (
        <div className="tools" key={ticket}>
          {recordLink(ticket)}
          <Button onClick={() => apply("stopProgress", { ticket, reason: "Removed from requester updates" })}>
            Stop sharing
          </Button>
        </div>
      ))}
      {session.user.modules.CHG && (
        <Form
          fields={[field("ticket", "Incident or request ID"), field("reason", "Reason for sharing")]}
          submit="Share progress"
          onSave={(o) => apply("shareProgress", { ...o, ticket: o.ticket.trim().toUpperCase() })}
        />
      )}
    </details>
  );
}
export function Workflows({ rows, startMonth, endMonth, kind, onKind, options, filters, onFilter }) {
  const [selected, select] = state(null),
    [page, setPage] = state(0);
  const current = (rows || []).filter((r) => r.kind === kind),
    visible = current.filter((r) => selected === "all" || r.state === selected);
  const cursor = Math.min(page, Math.max(0, Math.ceil(visible.length / 8) - 1));
  const filtered = Object.keys(filters).length > 0;
  const plural = cards[kind].toLowerCase() + "s";
  const title = filtered
    ? current.length + " of " + options[kind].total + " " + plural
    : "All " + plural + " · " + current.length;
  function toggle(stage) {
    select(selected === stage ? null : stage);
    setPage(0);
  }
  const flow = paths[kind],
    main = flow.main;
  const other = [...new Set(current.map((r) => r.state).filter((s) => !main.includes(s)))];
  function stage(s) {
    const count = current.filter((r) => r.state === s).length;
    return (
      <button key={s} disabled={!count} aria-pressed={selected === s} onClick={() => toggle(s)}>
        <small>{s}</small>
        <strong>{count.toLocaleString()}</strong>
        <i>
          <b style={{ width: (100 * count) / (current.length || 1) + "%" }} />
        </i>
      </button>
    );
  }
  return (
    <section className="surface">
      <div className="row-title">
        <div>
          <h2>Workflow status</h2>
          <p className="fine">
            {rows
              ? "Current stages for work opened " +
                (startMonth === endMonth
                  ? "in " + monthTitle(endMonth)
                  : "from " + monthTitle(startMonth) + " through " + monthTitle(endMonth))
              : "Updating report…"}
          </p>
        </div>
        <Segments
          label="Workflow"
          options={workflows.map((k) => [k, cards[k] + "s · " + options[k].total])}
          value={kind}
          onPick={onKind}
        />
      </div>
      <ExecutiveFilters
        kind={kind}
        options={options[kind]}
        filters={filters}
        onChange={(next) => {
          select(null);
          setPage(0);
          onFilter(next);
        }}
      />
      {rows && (
        <>
          <div className="scope-summary">
            <strong aria-live="polite">{title}</strong>
            {current.length ? (
              <button className="link" aria-expanded={selected === "all"} onClick={() => toggle("all")}>
                {selected === "all" ? "Hide records" : "View records →"}
              </button>
            ) : (
              <span>No matching records opened in this period.</span>
            )}
          </div>
          <div className="stage-totals">{main.map(stage)}</div>
          <div className="alt-totals">
            {other.map(stage)}
            <a className="link" href={"#flows/" + kind}>
              {cards[kind]} process flow →
            </a>
          </div>
          {selected && visible.length > 0 && (
            <div className="cohort" aria-live="polite">
              <div className="row-title">
                <h3>{selected === "all" ? title : selected + " · " + visible.length}</h3>
                <Button
                  onClick={() =>
                    api("reports/drill", { ids: visible.map((r) => r.id) }, null, "workflow.csv")
                  }
                >
                  Export CSV
                </Button>
              </div>
              <Table
                rows={visible.slice(8 * cursor, 8 * cursor + 8)}
                columns={{
                  Record: (r) => reportSource(r.id),
                  Summary: "title",
                  ...(selected === "all" && { Status: "state" }),
                  Priority: "priority",
                  ...(kind === "INC" && { Impact: "impact" }),
                  ...(kind === "CHG" && { Risk: "risk" }),
                  ...(kind !== "REQ" && {
                    "Affected CI / asset": (r) =>
                      r.items.length ? <div className="affected-links">{r.items.map(reportSource)}</div> : "—",
                  }),
                  "Assigned team": "team",
                  Owner: (r) => r.owner || "—",
                }}
              />
              {visible.length > 8 && (
                <div className="tools">
                  <button disabled={!cursor} onClick={() => setPage(cursor - 1)}>
                    Previous
                  </button>
                  {cursor + 1} / {Math.ceil(visible.length / 8)}
                  <button disabled={(cursor + 1) * 8 >= visible.length} onClick={() => setPage(cursor + 1)}>
                    Next
                  </button>
                </div>
              )}
            </div>
          )}
        </>
      )}
    </section>
  );
}
