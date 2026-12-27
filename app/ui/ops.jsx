import {
  api,
  load,
  Wait,
  state,
  session,
  has,
  date,
  go,
  Form,
  field,
  choice,
  Button,
  Table,
  recordLink,
  cards,
} from "./base";
import { canCreate } from "./navigation";
const when = (name, label) => field(name, label, "datetime-local");
const person = (key, label) => choice(key, label, session.user.people || []);
const note = (name, label) => field(name, label, "textarea");
const assetFields = () => [
  field("type", "Configuration type"),
  choice("criticality", "Criticality", ["High", "Medium", "Low"]),
];
function definition(kind) {
  switch (kind) {
    case "CI":
      return assetFields();
    case "AST":
      return [
        ...assetFields(),
        field("tag", "Asset tag"),
        field("class", "Asset class"),
        choice("location", "Location", session.user.org.locations),
        ...["serial", "vendor", "model", "cost", "warranty", "purchased", "renewal", "seats"].map((k) =>
          field(
            k,
            k,
            ["cost", "seats"].includes(k)
              ? "number"
              : ["warranty", "renewal", "purchased"].includes(k)
                ? "date"
                : "text",
            false,
          ),
        ),
      ];
    case "KB":
      return [
        note("article", "Article"),
        choice("audience", "Audience", ["All", ...Object.keys(session.user.org.groups)]),
        field("tags", "Tags", "text", false),
      ];
    case "PRB":
      return [note("description", "Symptoms"), note("impact", "Business impact")];
    case "CHG":
      return [
        choice("type", "Change type", ["Normal", "Standard", "Emergency"]),
        { ...field("template", "Template ID"), when: "type", equals: "Standard" },
        { ...note("justification", "Emergency justification"), when: "type", equals: "Emergency" },
        field("asset", "Affected asset or CI ID"),
        choice("risk", "Risk", ["Low", "Medium", "High"]),
        field("impact", "Business impact"),
        person("implementer", "Implementer"),
        person("validator", "Validator"),
        when("start", "Planned start"),
        when("end", "Planned finish"),
        note("test", "Test evidence"),
        note("steps", "Implementation steps"),
        note("rollback", "Rollback plan"),
        note("success", "Success criteria"),
      ];
    default:
      return [];
  }
}
export function NewWork({ source, initial }) {
  const linked = load(source ? "records/" + source : null);
  const available = session.user.profile.modules.filter((k) => !["INC", "REQ"].includes(k) && canCreate(k));
  const [kind, set] = state(source ? "KB" : initial || available[0]);
  if (!available.includes(kind)) return <p role="status">This form is unavailable.</p>;
  if (source && !linked?.id) return <Wait data={linked} />;
  return (
    <section className="box panel">
      <h1>
        {initial || source
          ? kind === "KB"
            ? "New article"
            : "New " + cards[kind].toLowerCase()
          : "Create work"}
      </h1>
      {!initial && !source && (
        <div className="tools">
          {available.map((k) => (
            <Button key={k} primary={kind === k} onClick={() => set(k)}>
              {cards[k]}
            </Button>
          ))}
        </div>
      )}
      {kind && (
        <Form
          key={kind}
          initial={source ? { article: linked.data.resolution, service: linked.service } : {}}
          fields={[
            source &&
              kind === "KB" &&
              field("redacted", "Reviewed for private information and redacted", "checkbox"),
            field("title", "Title"),
            choice("team", "Team", session.user.profile.groups),
            choice("service", "Service", session.user.org.services),
            ...definition(kind),
          ]}
          submit={"Create " + cards[kind]}
          onSave={async (o, key) =>
            go(
              "record/" +
                (await api("records", { ...o, kind, ...(source && { fromRecord: source }) }, key)).id,
            )
          }
        />
      )}
    </section>
  );
}
const reason = field("reason", "Reason"),
  evidence = note("evidence", "Evidence");
export function opsActions(r) {
  if (!r.it) return [];
  const s = r.state,
    b = r.data,
    items = [
      [
        "link",
        "Link record",
        field("target", "Target ID"),
        choice("relation", "Relation", [
          "affects",
          "runs on",
          "depends on",
          "supports",
          "fixes",
          "explains",
          "related",
        ]),
      ],
    ];
  const add = (from, ...actions) => {
    if (from.split("|").includes(s)) items.push(...actions);
  };
  switch (r.kind) {
    case "AST":
      add("Ordered", ["receive", "Receive"]);
      add("Received|Returned|Repair", ["stock", "Put in stock"]);
      add("In stock", [
        "assign",
        "Assign",
        person("custodian", "Custodian"),
        field("returnDue", "Loan return date", "date", false),
      ]);
      add(
        "Assigned",
        ["move", "Transfer", person("custodian", "Custodian"), reason],
        ["returnAsset", "Return to desk"],
        ["lost", "Mark lost"],
        ["stolen", "Mark stolen"],
      );
      add("In stock|Returned", ["repair", "Repair"]);
      add("In stock|Repair|Lost|Stolen|Returned", ["retire", "Retire"]);
      add("Retirement", ["dispose", "Approve disposal", evidence]);
      if (b.seats)
        items.push(
          ["allocate", "Allocate seat", person("holder", "User")],
          ["release", "Release seat", person("holder", "User")],
        );
      break;
    case "CI":
      add("Active", ["retire", "Retire"]);
      break;
    case "PRB":
      add("New", ["triage", "Triage"]);
      add("Triage", ["investigate", "Investigate"]);
      add(
        "Investigation",
        ["knownError", "Record known error", note("workaround", "Workaround")],
        ["plan", "Plan fix", note("root", "Root cause"), note("corrective", "Action"), when("due", "Due")],
      );
      add("Fix planned", ["verify", "Verify fix", field("change", "Successful change ID")]);
      add("Verification", ["resolve", "Resolve", evidence]);
      add("Resolved", ["close", "Close"]);
      add("Resolved|Closed", ["reopen", "Reopen", reason]);
      break;
    case "KB":
      add("Draft|Review due", ["review", "Submit for review"]);
      if (has("publisher"))
        add(
          "In review",
          ["publish", "Publish", when("reviewDue", "Review by")],
          ["return", "Return", reason],
        );
      add(
        "Published|Review due|Draft",
        [
          "revise",
          "Revise",
          note("article", "Revision text"),
          choice("audience", "Audience", ["All", ...Object.keys(session.user.org.groups)]),
        ],
        ["rollbackArticle", "Restore revision", field("revision", "Version", "number")],
        ["retire", "Retire"],
      );
      break;
    case "CHG":
      add("Draft", ["assess", "Assess"]);
      add("Assessment", ["route", "Send for approval"]);
      add("Approval|Approved|Scheduled|Assessment", [
        "revise",
        "Reschedule and reassess",
        when("start", "Start"),
        when("end", "End"),
      ]);
      add("Approved", ["schedule", "Schedule", field("reason", "Exception reason", "text", false)]);
      if (b.implementer === session.user.id) add("Scheduled", ["implement", "Implement"]);
      add("Implementing", ["test", "Finish implementation", evidence]);
      if (b.validator === session.user.id && b.implementer !== session.user.id)
        add("Validation", ["validate", "Validate", evidence]);
      add("Implementing|Validation", ["fail", "Mark failed", reason]);
      add("Failed", ["rollback", "Roll back", evidence]);
      add("Review", ["close", "Close", note("review", "Retrospective")]);
      add("Draft|Assessment|Approval|Approved|Scheduled", ["cancelChange", "Cancel change", reason]);
      break;
  }
  return items;
}
const columns = { ID: (t) => recordLink(t.id), Title: "title", Owner: "owner", State: "state" };
export function Extras({ r, apply }) {
  const trace = load(r.it ? "trace/" + r.id : null);
  const b = r.data;
  return (
    <>
      {b.article && (
        <>
          <p>{b.article}</p>
          {(b.published || !r.it) && (
            <>
              Was this helpful? <Button onClick={() => apply("helpful", { helpful: true })}>Yes</Button>{" "}
              <Button onClick={() => apply("helpful", { helpful: false })}>No</Button>
            </>
          )}
        </>
      )}
      {r.conflicts?.length > 0 && <p role="alert">Conflicts · {r.conflicts.join(", ")}</p>}
      {r.it && (
        <details>
          <summary>Record fields and dependencies</summary>
          <p>Record version {r.version}</p>
          <dl>
            {Object.entries(b)
              .filter(([k]) => !["sla", "plan", "article", "description"].includes(k))
              .map(([k, v]) => (
                <div key={k}>
                  <dt>{k}</dt>
                  <dd>{typeof v === "object" ? JSON.stringify(v) : String(v)}</dd>
                </div>
              ))}
          </dl>
          {r.custody && (
            <Table
              rows={r.custody}
              columns={{ Holder: "holder", From: (t) => date(t.assigned), Until: (t) => date(t.ended) }}
            />
          )}
          {trace?.impact && (
            <>
              <h3>Downstream impact</h3>
              <Table rows={trace.impact} columns={columns} />
              <h3>Upstream dependencies</h3>
              <Table rows={trace.dependencies} columns={columns} />
            </>
          )}
        </details>
      )}
    </>
  );
}
