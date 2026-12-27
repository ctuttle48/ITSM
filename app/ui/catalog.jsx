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
} from "./base";
const reason = field("reason", "Reason");
function fields(def, data = {}) {
  return def.fields.map((f) => ({
    ...f,
    options: f.type === "user" ? data.users : f.type === "asset" ? data.assets : f.options,
    type: { attachment: "file", dropdown: "text" }[f.type] || f.type,
    required: f.required === true && f.type !== "checkbox",
  }));
}
export function Catalog() {
  const data = load("catalog"),
    [current, set] = state();
  if (!data?.rows) return <Wait data={data} />;
  return (
    <section className="box panel">
      <h1>Request a service</h1>
      <div className="tools">
        {data.rows.map((item) => (
          <Button key={item.item} onClick={() => set(item)}>
            {item.name}
          </Button>
        ))}
      </div>
      {!data.rows.length && <p>No services available for your profile.</p>}
      {current && (
        <div className="narrow" key={current.item}>
          <h2>{current.name}</h2>
          <p>Expected completion · {current.hours} support hours</p>
          <Form
            fields={[
              ...fields(current, data),
              has("onBehalf") && {
                ...choice("_onBehalf", "Order for", session.user.people),
                required: false,
              },
            ]}
            draft
            submit="Submit request"
            onSave={async (answers, key, draft) => {
              const onBehalf = answers._onBehalf;
              delete answers._onBehalf;
              go(
                "record/" +
                  (await api("records", { kind: "REQ", item: current.item, answers, draft, onBehalf }, key))
                    .id,
              );
            }}
          />
        </div>
      )}
    </section>
  );
}
export function Queue({ refresh }) {
  const x = load("catalog/approvals"),
    [overdue, set] = state(false),
    y = load("catalog/tasks?overdue=" + overdue);
  if (!x?.rows || !y?.rows) return <Wait data={x?.error ? x : y} />;
  return (
    <>
      {has("approve") && (
        <section className="box panel">
          <h1>Pending approvals</h1>
          {!x.rows.length && <p>Nothing waiting.</p>}
          {x.rows.map((r) => (
            <article key={r.record + r.voter}>
              <h3>
                {r.record} · {r.title}
              </h3>
              <p>
                {r.votes} of {r.required} votes · Seat for {r.voter}
              </p>
              <Form
                fields={[choice("decision", "Decision", ["Approve", "Return", "Reject"]), reason]}
                submit="Record decision"
                onSave={async (o) => {
                  await api("catalog/vote", { ...o, record: r.record, voter: r.voter, stage: r.stage });
                  refresh();
                }}
              />
            </article>
          ))}
          <details>
            <summary>Delegate my decisions</summary>
            <Form
              fields={[
                field("substitute", "Delegate ID"),
                field("starts", "Start", "datetime-local"),
                field("ends", "End", "datetime-local"),
                reason,
              ]}
              onSave={async (o) => {
                await api("catalog/delegate", o);
                refresh();
              }}
            />
          </details>
        </section>
      )}
      {has("agent") && (
        <section className="box panel">
          <div className="heading">
            <h2>Fulfillment tasks</h2>
            <Button onClick={() => set(!overdue)}>{overdue ? "Show all" : "Overdue only"}</Button>
          </div>
          {!y.rows.length && <p>No matching tasks.</p>}
          {y.rows.map((t) => (
            <details key={t.id}>
              <summary>
                {t.record} · {t.title} · {t.team} · {t.status}
              </summary>
              <p>Due {date(t.due)}</p>
              {Object.entries(t.answers).map(([k, v]) => (
                <p key={k}>
                  {k} · {String(v)}
                </p>
              ))}
              {t.status !== "Waiting" && (
                <Form
                  fields={[
                    choice("status", "Outcome", ["Done", "Failed", "Reassign"], "Done"),
                    t.requires_asset && {
                      ...field("asset", "Assigned asset ID"),
                      when: "status",
                      equals: "Done",
                    },
                    t.requires_evidence && {
                      ...field("evidence", "Delivery evidence"),
                      when: "status",
                      equals: "Done",
                    },
                    {
                      ...choice("team", "New team", Object.keys(session.user.org.groups)),
                      when: "status",
                      equals: "Reassign",
                    },
                    field("reason", "Reason for failure or reassignment", "text", false),
                  ]}
                  initial={{ status: "Done" }}
                  onSave={async (o) => {
                    await api("catalog/task", { ...o, id: t.id, record: t.record });
                    refresh();
                  }}
                />
              )}
            </details>
          ))}
        </section>
      )}
    </>
  );
}
export function Survey({ r, refresh }) {
  const items = load(r.state === "Draft" && r.mine && r.kind === "REQ" ? "catalog" : null);
  const item = items?.rows?.find((x) => x.item === r.data.item);
  return (
    <>
      {item && (
        <Form
          initial={r.myAnswers}
          fields={fields(item, items)}
          submit="Submit draft"
          onSave={async (answers) => {
            await api("records/" + r.id, { action: "submit", answers, version: r.version });
            refresh();
          }}
        />
      )}
      {r.myAnswers && (
        <details>
          <summary>My request details</summary>
          <dl>
            {Object.entries(r.myAnswers).map(([k, v]) => (
              <div key={k}>
                <dt>{k}</dt>
                <dd>{String(v)}</dd>
              </div>
            ))}
          </dl>
        </details>
      )}
      {r.approval && (
        <p>
          Approvals · {r.approval.votes} of {r.approval.required} votes received
        </p>
      )}
      {r.tasks?.length > 0 && (
        <Table
          rows={r.tasks}
          columns={{
            Task: "title",
            Team: "team",
            Status: "status",
            Required: (t) => (t.mandatory ? "Yes" : "No"),
            Due: (t) => date(t.due),
          }}
        />
      )}
      {r.survey && (
        <>
          <h2>How was the service?</h2>
          <Form
            fields={[
              choice("score", "Rating (5 is best)", [1, 2, 3, 4, 5]),
              field("comment", "Comment", "textarea", false),
            ]}
            submit="Send rating"
            onSave={async (o) => {
              await api("catalog/rate", { record: r.id, ...o });
              refresh();
            }}
          />
        </>
      )}
    </>
  );
}
const teams = () => Object.keys(session.user.org.groups);
function Editor({ initial, refresh, rows }) {
  const [item, key] = state(initial.item);
  const [def, update] = state(initial.definition);
  const [preview, show] = state();
  const set = (name, value) => update({ ...def, [name]: value });
  function edit(k, index, value) {
    let list = [...def[k]];
    if (value) list[index] = value;
    else list.splice(index, 1);
    set(k, list);
    show(null);
  }
  function move(k, i) {
    const list = def[k].slice();
    [list[i - 1], list[i]] = [list[i], list[i - 1]];
    set(k, list);
  }
  const editOptions = (k, row, i) => {
    const change = (name, v) => edit(k, i, { ...row, [name]: v });
    const option = (name, label, options) => (
      <label>
        {label}
        <select value={row[name] || ""} onChange={(e) => change(name, e.target.value)}>
          {options.map((v) => (
            <option key={v}>{v}</option>
          ))}
        </select>
      </label>
    );
    const input = (name, label) => (
      <label>
        {label}
        <input value={row[name] ?? ""} onChange={(e) => change(name, e.target.value)} />
      </label>
    );
    const check = (name, label) => (
      <label>
        <input type="checkbox" checked={!!row[name]} onChange={(e) => change(name, e.target.checked)} />
        {label}
      </label>
    );
    return (
      <div className="panel box" key={i}>
        <div className="heading">
          <b>
            {i + 1}. {row.label || row.name || (row.manager ? "Manager decision" : "Vote")}
          </b>
          <div>
            {i > 0 && <Button onClick={() => move(k, i)}>Move up</Button>}{" "}
            <Button onClick={() => edit(k, i)}>Remove</Button>
          </div>
        </div>
        <div className="tools">
          {k === "stages" ? (
            <>
              {check("manager", "Manager")}
              <label>
                Voter IDs
                <input
                  value={(row.voters || []).join(",")}
                  onChange={(e) =>
                    change(
                      "voters",
                      e.target.value.split(",").map((s) => s.trim()),
                    )
                  }
                />
              </label>
              <label>
                Required %
                <input
                  type="number"
                  min="1"
                  max="100"
                  value={row.percent ?? 100}
                  onChange={(e) => change("percent", Number(e.target.value))}
                />
              </label>
            </>
          ) : (
            <>
              {input("name", k === "fields" ? "Field key" : "Task")}
              {k === "fields" ? (
                <>
                  {input("label", "Label")}
                  {option("type", "Type", [
                    "text",
                    "number",
                    "date",
                    "dropdown",
                    "checkbox",
                    "user",
                    "asset",
                    "attachment",
                  ])}
                  {row.type === "dropdown" && (
                    <label>
                      Choices
                      <input
                        value={(row.options || []).join(",")}
                        onChange={(e) => change("options", e.target.value.split(","))}
                      />
                    </label>
                  )}
                  {check("required", "Required")}
                </>
              ) : (
                <>
                  {option("team", "Team", teams())}
                  {check("sequential", "After previous")}
                  {check("evidence", "Require evidence")}
                  {check("asset", "Require asset")}
                </>
              )}
            </>
          )}
          {option("when", "If field", [
            "",
            ...def.fields.slice(0, k === "fields" ? i : undefined).map((x) => x.name),
          ])}
          {row.when && (
            <label>
              Equals
              <input
                value={String(row.equals ?? "")}
                onChange={(e) => {
                  const v = e.target.value;
                  change("equals", v === "true" ? true : v === "false" ? false : v);
                }}
              />
            </label>
          )}
        </div>
      </div>
    );
  };
  return (
    <>
      <div className="tools">
        <label>
          Item key
          <input value={item} onChange={(e) => key(e.target.value)} />
        </label>
        <label>
          Item name
          <input value={def.name} onChange={(e) => set("name", e.target.value)} />
        </label>
        <label>
          Team
          <select value={def.team} onChange={(e) => set("team", e.target.value)}>
            {teams().map((v) => (
              <option key={v}>{v}</option>
            ))}
          </select>
        </label>
        <label>
          Service
          <select value={def.service} onChange={(e) => set("service", e.target.value)}>
            {session.user.org.services.map((v) => (
              <option key={v}>{v}</option>
            ))}
          </select>
        </label>
        <label>
          Hours
          <input type="number" value={def.hours} onChange={(e) => set("hours", Number(e.target.value))} />
        </label>
        <label>
          Eligible department
          <input value={def.department || ""} onChange={(e) => set("department", e.target.value)} />
        </label>
      </div>
      {["fields", "stages", "tasks"].map((k) => (
        <details key={k}>
          <summary>
            {k} ({def[k].length})
          </summary>
          {def[k].map((r, i) => editOptions(k, r, i))}
          <Button
            onClick={() =>
              edit(
                k,
                def[k].length,
                {
                  fields: { name: "field" + (def.fields.length + 1), type: "text", label: "New field" },
                  stages: { manager: true },
                  tasks: { team: "IT", name: "New task" },
                }[k],
              )
            }
          >
            Add {k.slice(0, -1)}
          </Button>
        </details>
      ))}
      <details>
        <summary>Preview form and test a branch</summary>
        <Form
          fields={fields(def)}
          submit="Test without sending"
          onSave={async (answers) =>
            show((await api("catalog/publish", { item, definition: def, answers, mode: "preview" })).steps)
          }
        />
        {preview && <pre>{JSON.stringify(preview, null, 2)}</pre>}
      </details>
      <details>
        <summary>Advanced settings and team field access</summary>
        <Form
          key={JSON.stringify(def)}
          fields={[field("definition", "Workflow definition", "json")]}
          initial={{ definition: def }}
          submit="Apply to editor"
          onSave={(o) => update(o.definition)}
        />
      </details>
      <Form
        fields={[choice("mode", "Version action", ["draft", "publish", "retire"]), reason]}
        onSave={async (o) => {
          await api("catalog/publish", {
            ...o,
            item,
            definition: def,
            revision: rows.find((x) => x.item === item)?.revision || 0,
          });
          refresh();
        }}
      />
    </>
  );
}
export function Builder({ refresh }) {
  const x = load("catalog/history"),
    [index, set] = state(0);
  if (!x?.rows) return <Wait data={x} />;
  const list = [
    {
      item: "",
      definition: {
        name: "",
        hours: 40,
        team: "IT",
        service: "Workplace",
        fields: [],
        stages: [],
        tasks: [],
      },
    },
    ...x.rows,
  ];
  return (
    <section className="panel box">
      <h1>Workflow builder</h1>
      <p>
        Open a version to edit. Change its key to clone it, or publish an older version to restore its steps.
      </p>
      <select aria-label="Version" onChange={(e) => set(Number(e.target.value))}>
        {list.map((r, i) => (
          <option key={i} value={i}>
            {i ? r.item + " · v" + r.revision + " · " + r.status : "New catalog item"}
          </option>
        ))}
      </select>
      {has("agent") && (
        <details>
          <summary>Migrate an untouched request and restart approvals</summary>
          <Form
            fields={[
              field("record", "Request ID"),
              field("version", "Expected record version", "number"),
              field("revision", "Published item revision", "number"),
              reason,
            ]}
            submit="Migrate"
            onSave={async (o) => {
              await api("catalog/migrate", o);
              refresh();
            }}
          />
        </details>
      )}
      <Editor key={index} initial={list[index]} rows={x.rows} refresh={refresh} />
    </section>
  );
}
