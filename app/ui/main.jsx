import {
  api,
  load,
  Wait,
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
  Rows,
  Dialog,
  Table,
  recordLink,
  cards,
  duration,
} from "./base";
import { Header, moduleNames } from "./navigation";
import { Catalog, Queue, Survey, Builder } from "./catalog";
import { NewWork, Extras, opsActions } from "./ops";
import { ChangePlan, Changes } from "./changes";
import { TicketProgress, Journey, MyChanges, Processes, ShareProgress, SharedChanges } from "./flow";
import { ReportCharts, Sources } from "./charts";
import { Executive, Metrics, Reports, Download, Health, Data, ReportMonth, currentMonth } from "./report";
async function sso() {
  const result = await api("oidc/start", {});
  sessionStorage.oidc = result.state;
  location.assign(result.url);
}
import { Controls, Customer } from "./admin";
const reason = field("reason", "Reason");
const personas = [
  ["standard", "Standard User", "Report issues and track requests", "M16 21v-2a6 6 0 0 0-12 0v2 M14 7a4 4 0 1 1-8 0 4 4 0 0 1 8 0 M19 8v6m-3-3h6"],
  ["engineer", "IT Engineer", "Investigate and resolve tickets", "M8 7l-5 5 5 5m8-10 5 5-5 5M14 4l-4 16"],
  ["itsmadmin", "ITSM Admin", "Manage accounts and settings", "M12 2l9 4v5c0 5-5 9-9 11-4-2-9-6-9-11V6z M8 12l3 3 5-6"],
  ["executive", "Executive User", "Explore reporting and metrics", "M3 3v18h18M8 17v-5m5 5V5m5 12V9"],
];
function Login({ info }) {
  const testing = location.hash === "#personas";
  const [selected, select] = state("");
  effect(() => {
    if (selected) document.querySelector(".persona-login input[type=password]")?.focus();
  }, [selected]);
  async function login(body) {
    const login = await api("login", body);
    if (testing) sessionStorage.personaTest = "1";
    else sessionStorage.removeItem("personaTest");
    sessionStorage.desk = login.token;
    location.hash = login.home;
    location.reload();
  }
  return (
    <div className={testing ? "sign persona-login" : "sign"}>
      <div className="panel">
        <img width="145" src={info.org.logo || "/emprise.svg"} alt="Emprise Bank" />
        <h1>{testing ? "Choose your test account" : info.org.name}</h1>
        {testing && (
          <>
            <p>Select a role, then enter your tester password.</p>
            <div className="persona-grid">
              {personas.map(([id, name, hint, icon]) => (
                <button type="button" key={id} aria-pressed={selected === id}
                  onClick={() => {
                    select(id);
                    if (selected === id) document.querySelector(".persona-login input[type=password]")?.focus();
                  }}>
                  <svg aria-hidden="true" viewBox="0 0 24 24" width="26" height="26" fill="none"
                    stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round">
                    <path d={icon} />
                  </svg>
                  <strong>{name}</strong>
                  <span>{hint}</span>
                </button>
              ))}
            </div>
            {selected && (
              <Form key={selected}
                fields={[field("password", "Password", "password"),
                  field("otp", "Authenticator code (if enabled)", "text", false)]}
                submit={"Sign in as " + personas.find(([id]) => id === selected)[1]}
                onSave={(body) => login({ ...body, id: selected })} />
            )}
            <a href="#login">Use another account</a>
          </>
        )}
        {!testing && !info.demo && <a href="#personas">Choose a test account</a>}
        {info.entra && <Button onClick={sso}>Sign in with Microsoft</Button>}
        {sessionStorage.loginError && <p role="alert">{sessionStorage.loginError}</p>}
        {testing ? null : info.demo ? (
          <>
            <p>Local training workspace. Use fictional information only.</p>
            {Object.entries({
              alex: "Alex · Requester",
              tech: "Jordan · IT agent",
              manager: "Casey · Manager",
              facilities: "Taylor · Facilities",
              lead: "Morgan · Incident lead",
              admin: "Riley · Administrator",
              reviewer: "Change reviewer",
              sam: "Sam · Technology",
            }).map(([id, name]) => (
              <Button key={id} onClick={() => login({ id, demo: true })}>
                {name} →
              </Button>
            ))}
          </>
        ) : (
          <Form
            fields={[
              field("id", "Account"),
              field("password", "Password", "password"),
              field("otp", "Authenticator code", "text", false),
            ]}
            submit="Sign in"
            onSave={login}
          />
        )}
      </div>
    </div>
  );
}
const urgency = ["High", "Medium", "Low"];
function Incident({ parent }) {
  const [query, set] = state("");
  const help = load(query.length >= 3 ? "suggest?q=" + encodeURIComponent(query) : null);
  return (
    <section className="panel box narrow">
      <h1>Report an issue</h1>
      {help && (
        <div className="tools">
          {[...(help.guides || []), ...(help.incidents || [])].map((item) => (
            <a key={item.id} href={"#record/" + item.id} className="link">
              {item.id} · {item.title}
            </a>
          ))}
        </div>
      )}
      <Form
        onChange={(o) => set(o.title || "")}
        fields={[
          field("title", "Short summary"),
          choice("service", "Affected service", session.user.org.services),
          field("description", "Symptoms and business impact", "textarea"),
          choice("impact", "Impact", urgency, "Medium"),
          choice("urgency", "Urgency", urgency, "Medium"),
          field("asset", "Affected asset ID", "text", false),
          field("started", "Outage started (device time)", "datetime-local", false),
        ]}
        submit="Report issue"
        onSave={async (o, key) =>
          go("record/" + (await api("records", { kind: "INC", ...o, parent }, key)).id)
        }
      />
    </section>
  );
}
function Home() {
  const [q, set] = state("");
  const me = session.user;
  const recent = load("records?view=mine&size=5");
  return (
    <>
      <div className="hero">
        <div className="wrap">
          <div>
            <h1>
              How can we help<span>?</span>
            </h1>
            <form
              className="search"
              onSubmit={(e) => {
                e.preventDefault();
                go("list/" + encodeURIComponent(q));
              }}
            >
              <input
                type="search"
                aria-label="Search"
                placeholder="Search tickets or articles"
                value={q}
                onChange={(e) => set(e.target.value)}
              />
              <button>Search</button>
            </form>
          </div>
          <img src="/support.svg" alt="" />
        </div>
      </div>
      <div className="wrap content">
        <div className="grid">
          {[
            ["INC", "new", "Report an issue", "Something stopped working."],
            ["REQ", "catalog", "Request a service", "Order equipment or ask for access."],
            ["KB", "knowledge", "Find an answer", "Browse published help articles."],
          ]
            .filter(([k]) => me.modules[k] && (k === "KB" || has("agent") || has("requester")))
            .map(([k, path, title, text]) => (
              <a className="panel card" href={"#" + path} key={path}>
                <span className="service-icon">
                  <svg
                    width="25"
                    height="25"
                    viewBox="0 0 24 24"
                    stroke="currentColor"
                    strokeWidth="1.8"
                    fill="none"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    aria-hidden="true"
                  >
                    <path
                      d={
                        {
                          INC: "M12 3 1.8 20h20.4L12 3Zm0 6v4m0 3v.3",
                          REQ: "M4 4h16v12H4zM2 20h20M9 10h6m-3-3v6",
                          KB: "M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14",
                        }[k]
                      }
                    />
                  </svg>
                </span>
                <strong>{title} →</strong>
                {text}
              </a>
            ))}
        </div>
        <section className="box panel">
          <div className="heading">
            <h2>My tickets</h2>
            <a className="link" href="#mine">
              View all →
            </a>
          </div>
          {me.modules.CHG && (
            <a href="#mine/changes" className="link">
              Change updates →
            </a>
          )}
          {recent?.rows ? <Rows rows={recent.rows} status={TicketProgress} /> : <Wait data={recent} />}
        </section>
      </div>
    </>
  );
}
function List({ path, arg }) {
  const module =
    path === "module" && Object.hasOwn(moduleNames, arg) ? arg : path === "knowledge" ? "KB" : "";
  const personal = path === "mine" && ["INC", "REQ"].includes(arg) ? arg : "";
  const [q, set] = state({
    q: path === "list" ? decodeURIComponent(arg || "") : "",
    view: path === "mine" ? "mine" : "",
    kind: module || personal,
    page: 0,
  });
  const changes = path === "mine" && arg === "changes";
  const data = load(changes ? null : "records?" + new URLSearchParams(q));
  const filter = (key, v) => set({ ...q, [key]: v, page: 0 });
  return (
    <section className="panel box">
      <h1>
        {personal
          ? "My " + moduleNames[personal].toLowerCase()
          : path === "mine"
            ? "My tickets"
            : path === "knowledge"
              ? "Knowledge base"
              : moduleNames[module] || "Workspace"}
      </h1>
      {path === "mine" && (
        <div className="row-title ticket-views">
          <div className="segments">
            <a href="#mine" aria-current={!changes && !personal ? "page" : undefined}>
              Incidents & requests
            </a>
            {session.user.modules.CHG && (
              <a href="#mine/changes" aria-current={changes ? "page" : undefined}>
                Change updates
              </a>
            )}
          </div>
          <a href="#flows" className="link">
            Process flows →
          </a>
        </div>
      )}
      {changes ? (
        <MyChanges />
      ) : (
        <>
          <div className="tools">
            <input
              type="search"
              placeholder="Search ID or text"
              aria-label="Search records"
              value={q.q}
              onChange={(e) => filter("q", e.target.value)}
            />
            {!module && !personal && (
              <select aria-label="Module" value={q.kind} onChange={(e) => filter("kind", e.target.value)}>
                <option value="">All modules</option>
                {Object.keys(session.user.modules).map((k) => (
                  <option key={k} value={k}>
                    {cards[k]}
                  </option>
                ))}
              </select>
            )}
            {!personal && (
              <select aria-label="Work view" value={q.view} onChange={(e) => filter("view", e.target.value)}>
                {Object.entries({
                  "": "All visible",
                  mine: "My tickets",
                  assigned: "Assigned to me",
                  unassigned: "Unassigned",
                  backlog: "Team backlog",
                  risk: "SLA at risk",
                }).map(([k, v]) => (
                  <option key={k} value={k}>
                    {v}
                  </option>
                ))}
              </select>
            )}
            <select aria-label="Sort" onChange={(e) => filter("sort", e.target.value)}>
              <option>Latest</option>
              <option value="priority">Priority</option>
              <option value="oldest">Oldest</option>
            </select>
          </div>
          {!data?.rows ? (
            <Wait data={data} />
          ) : (
            <>
              <Rows rows={data.rows} status={path === "mine" ? TicketProgress : undefined} />
              <div className="tools">
                <button disabled={!q.page} onClick={() => set({ ...q, page: q.page - 1 })}>
                  Previous
                </button>
                Page {q.page + 1} · {data.total} records
                <button
                  disabled={(q.page + 1) * 25 >= data.total}
                  onClick={() => set({ ...q, page: q.page + 1 })}
                >
                  Next
                </button>
              </div>
            </>
          )}
        </>
      )}
    </section>
  );
}
function actions(r) {
  if (!["INC", "REQ"].includes(r.kind)) return opsActions(r);
  if (r.state === "Draft") return r.mine ? [["cancel", "Cancel draft", reason]] : [];
  const b = r.data,
    s = r.state,
    out = [];
  const agent = (name, label) => choice(name, label, session.user.people);
  if (["Closed", "Canceled", "Rejected"].includes(s)) return out;
  if (r.mine && ["Resolved", "Fulfilled"].includes(s))
    out.push(["confirm", "Confirm and close"], ["reopen", "Report a problem", reason]);
  if (r.mine && s === "Clarification")
    out.push(["submit", "Return with clarification", field("text", "Clarification")]);
  if (r.it) {
    if (s === "In fulfillment")
      out.push(["fulfill", "Mark fulfilled", field("resolution", "Delivery summary")]);
    if (!r.owner) out.push(["claim", "Claim"]);
    if (s === "Assigned") out.push(["start", "Start work"]);
    if (s === "In progress")
      out.push([
        "resolve",
        "Resolve",
        field("code", "Resolution code"),
        field("resolution", "Public resolution", "textarea"),
        field("restored", "Restoration time", "datetime-local", false),
        ...(b.major
          ? [
              field("review", "Review action"),
              agent("actionOwner", "Action owner"),
              field("due", "Due", "datetime-local"),
            ]
          : []),
      ]);
    if (["Assigned", "In progress", "In fulfillment"].includes(s))
      out.push([
        "hold",
        "Place on hold",
        reason,
        field("nextReview", "Review at", "datetime-local"),
        field("requesterWait", "Waiting on requester", "checkbox", false),
      ]);
    if (s === "On hold") out.push(["resume", "Resume"]);
    out.push(
      [
        "transfer",
        "Transfer",
        choice("team", "Group", Object.keys(session.user.org.groups)),
        agent("owner", "Owner"),
        reason,
      ],
      ["share", "Share", agent("contact", "Contact"), reason],
      [
        "link",
        "Link work",
        field("target", "Record ID"),
        choice("relation", "Relationship", ["related", "affects", "duplicate of", "child of"]),
      ],
    );
    if (r.kind === "INC") {
      out.push([
        "priority",
        "Set priority",
        choice("priority", "Priority", ["P1", "P2", "P3", "P4"]),
        reason,
      ]);
      if (!b.major)
        out.push([
          "major",
          "Declare major",
          agent("lead", "Incident lead"),
          agent("communications", "Communications owner"),
          field("deadline", "Next update", "datetime-local"),
        ]);
      if (b.communications === session.user.id)
        out.push(["draftUpdate", "Draft update", field("text", "Audience update", "textarea")]);
      if (b.lead === session.user.id && b.draftUpdate) out.push(["approveUpdate", "Approve update"]);
    }
  }
  if (r.mine || r.it) out.push(["cancel", "Cancel work", reason]);
  return out;
}
function Record({ id, refresh }) {
  const r = load("records/" + id),
    [modal, open] = state(null);
  if (!r?.id) return <Wait data={r} />;
  const b = r.data,
    c = b.sla,
    closed = ["Canceled", "Rejected", "Closed"].includes(r.state);
  async function apply(action, o) {
    const result = await api("records/" + id, { action, version: r.version, ...o });
    if (result.transferred) go("list");
    refresh();
  }
  const next =
    b.next ||
    {
      New: "Service desk to assign",
      Assigned: "Owner to start work",
      "In progress": "IT to investigate",
      Resolved: "Requester to confirm",
      Fulfilled: "Requester to confirm",
      "Awaiting approval": "Approver to decide",
      "In fulfillment": "Team to deliver",
    }[r.state];
  return (
    <>
      <section className="box panel">
        <div className="tools">
          {id}
          <span className="status open">{r.state}</span>
          {r.priority} · {r.service} · {r.owner || r.team}
        </div>
        <h1>{r.title}</h1>
        <p>{b.description}</p>
        {b.resolution && r.it && session.user.modules.KB && (
          <a className="link" href={"#create/" + id}>
            Draft an article from this resolution
          </a>
        )}
        {r.kind === "INC" && r.mine && r.state === "Closed" && (
          <a className="link" href={"#new/" + id}>
            Open a linked follow-up
          </a>
        )}
        <Journey r={r} />
        {r.kind === "CHG" && (
          <div className="tools">
            <a className="link" href="#changes">
              Change control →
            </a>
            <a className="link" href="#calendar">
              Calendar →
            </a>
          </div>
        )}
        <Survey r={r} refresh={refresh} />
        <ChangePlan r={r} />
        <ShareProgress r={r} apply={apply} />
        <Extras r={r} apply={apply} />
        {next && (
          <p className="note">
            {next}
            {b.nextReview ? " · " + date(b.nextReview) : ""}
          </p>
        )}
        {["priorityReason", "majorUpdate", "draftUpdate", "reason", "resolution"].map(
          (k) =>
            b[k] && (
              <p key={k}>
                <strong>
                  {k[0].toUpperCase() +
                    k
                      .slice(1)
                      .replace(/([A-Z])/g, " $1")
                      .toLowerCase()}{" "}
                </strong>
                {b[k]}
              </p>
            ),
        )}
        {r.similar?.length > 0 && (
          <div className="tools">
            Other open incidents on this service {r.similar.map((x) => recordLink(x.id))}
          </div>
        )}
        <div className="tools">
          {actions(r).map(([a, label, ...fields]) => (
            <Button key={a} onClick={() => (fields.length ? open({ a, label, fields }) : apply(a, {}))}>
              {label}
            </Button>
          ))}
        </div>
        {modal && (
          <Dialog title={modal.label} close={() => open(null)}>
            <Form fields={modal.fields} submit={modal.label} onSave={(o) => apply(modal.a, o)} />
          </Dialog>
        )}
      </section>
      {r.changes?.length > 0 && <SharedChanges rows={r.changes} fromTicket />}
      {c && (
        <section className="panel box">
          <h2>Service levels</h2>
          <Table
            rows={["first", "finish"]}
            columns={{
              Clock: (n) => (n === "first" ? "First response" : "Completion"),
              Due: (n) => date(c[n + "Due"]),
              Elapsed: (n) => duration(c[n]),
              Paused: (n) => duration(n === "finish" ? c.paused : 0),
              Remaining: (n) => duration(Math.max(0, c.rule[n] * 60 - c[n])),
              Status: (n) =>
                c[n] > c.rule[n] * 60
                  ? "Breached"
                  : c[n + "At"]
                    ? "Met"
                    : c.waiting && n === "finish"
                      ? "Paused"
                      : "Running",
            }}
          />
        </section>
      )}
      {r.links.length > 0 && (
        <section className="panel box">
          <h2>Related work</h2>
          <Table
            rows={r.links}
            columns={{
              ID: (x) => recordLink(x.id),
              Relation: "relation",
              Title: "title",
              Owner: "owner",
              Status: "state",
            }}
          />
        </section>
      )}
      <section className="panel box">
        <h2>Conversation</h2>
        {r.replies.map((x) => (
          <div className="note" key={x.id}>
            <strong>
              {x.actor} · {date(x.sent)} {x.private ? " · Internal" : ""}
            </strong>
            <p>{x.body}</p>
            {x.fileid && (
              <Button onClick={() => api("files/" + x.fileid, null, null, x.name)}>{x.name}</Button>
            )}
          </div>
        ))}
        {!closed && r.state !== "Draft" && (r.it || ["INC", "REQ"].includes(r.kind)) && (
          <Form
            fields={[
              field("text", "Reply", "textarea"),
              field("file", "Attachment", "file", false),
              r.it && field("internal", "Internal note", "checkbox", false),
            ]}
            submit="Send"
            onSave={(o) => apply(o.internal ? "note" : "reply", o)}
          />
        )}
      </section>
    </>
  );
}
function Dashboard() {
  const [filters, set] = state(() => ({ month: currentMonth() })),
    [ids, show] = state(null);
  function changePeriod(month) {
    const next = { ...filters };
    delete next.from;
    delete next.to;
    if (month) next.month = month;
    else delete next.month;
    set(next);
    show(null);
  }
  const data = load("dashboard?" + new URLSearchParams(filters));
  return (
    <div className="studio">
      <div className="page-title">
        <h1>Performance</h1>
        <a className="link" href="#custom">
          Build a custom report →
        </a>
      </div>
      <div className="cluster surface">
        {filters.month && <ReportMonth value={filters.month} onChange={changePeriod} />}
        <Button onClick={() => changePeriod(filters.month ? null : currentMonth())}>
          {filters.month ? "Custom date range" : "Use current month"}
        </Button>
      </div>
      <div className="report-filters surface">
        {["kind", "team", "service", "priority", "department", ...(filters.month ? [] : ["from", "to"])].map((k) => (
          <label key={k}>
            {
              {
                kind: "Module",
                team: "Team",
                service: "Service",
                priority: "Priority",
                department: "Department",
                from: "From",
                to: "Before",
              }[k]
            }
            {["from", "to"].includes(k) ? (
              <input
                type="date"
                onChange={(e) => {
                  const f = { ...filters };
                  if (e.target.value) f[k] = new Date(e.target.value).toISOString();
                  else delete f[k];
                  set(f);
                  show(null);
                }}
              />
            ) : (
              <select
                value={filters[k] || ""}
                onChange={(e) => {
                  set({ ...filters, [k]: e.target.value });
                  show(null);
                }}
              >
                <option value="">All</option>
                {{
                  kind: Object.keys(cards),
                  service: session.user.org.services,
                  team: Object.keys(session.user.org.groups),
                  department: session.user.org.departments,
                  priority: ["P1", "P2", "P3", "P4"],
                }[k].map((v) => (
                  <option key={v} value={v}>
                    {k === "kind" ? cards[v] : v}
                  </option>
                ))}
              </select>
            )}
          </label>
        ))}
      </div>
      {data?.states ? (
        <>
          <ReportCharts data={data} show={show} />
          <section className="surface">
            <h2>Opened by current status</h2>
            <Table
              rows={data.states}
              columns={{
                Status: "state",
                Count: "n",
                Records: (r) => (
                  <button className="barlink" onClick={() => show(r.ids)}>
                    <span style={{ width: (100 * r.n) / Math.max(...data.states.map((x) => x.n)) + "%" }} />
                    {r.n} · Show
                  </button>
                ),
              }}
            />
            <details>
              <summary>Monthly trend</summary>
              <Table
                rows={data.trend}
                columns={{
                  Month: "month",
                  Module: "kind",
                  Measure: "label",
                  Count: (r) => <Button onClick={() => show(r.ids)}>{r.n}</Button>,
                }}
              />
            </details>
            <details>
              <summary>Timing, outcomes and utilization</summary>
              <Table
                rows={data.operations}
                columns={{
                  Module: "kind",
                  Measure: "label",
                  Count: (r) => <Button onClick={() => show(r.ids)}>{r.n}</Button>,
                  Mean: "mean",
                  Median: "median",
                }}
              />
            </details>
            <Metrics filters={filters} show={show} />
            <h2>Module breakdown</h2>
            <Table
              rows={data.breakdowns}
              columns={{
                Module: (r) => cards[r.kind],
                Category: "category",
                Status: "state",
                Count: (r) => <Button onClick={() => show(r.ids)}>{r.n} · View</Button>,
              }}
            />
            <h2>Service levels</h2>
            <Table
              rows={["first", "finish"]}
              columns={{
                Clock: (n) => (n === "first" ? "First response" : "Completion"),
                Attainment: (n) => (data[n].rate === "No data" ? "No data" : data[n].rate + "%"),
                Met: (n) => <Button onClick={() => show(data[n].met)}>{data[n].met.length}</Button>,
                Completed: (n) => (
                  <Button onClick={() => show(data[n].completed)}>{data[n].completed.length}</Button>
                ),
                "Open breaches": (n) => (
                  <Button onClick={() => show(data[n].overdue)}>{data[n].overdue.length}</Button>
                ),
              }}
            />
            {ids && <Sources ids={ids} close={() => show(null)} />}
            <h2>Feedback by invitation cohort</h2>
            <Table
              rows={data.feedback}
              columns={{
                Service: "service",
                Group: "team",
                Type: "kind",
                Invites: "invites",
                Responses: "responses",
                "Response %": "response",
                "Satisfied %": (r) => r.satisfied ?? "No data",
              }}
            />
          </section>
        </>
      ) : (
        <Wait data={data} />
      )}
    </div>
  );
}
function Admin({ refresh }) {
  const x = load("admin");
  if (!x?.settings) return <Wait data={x} />;
  return (
    <section className="panel box">
      <h1>Administration</h1>
      <Controls data={x} refresh={refresh} />
      <Health x={x} />
      {x.settings.map((s) => (
        <details key={s.name}>
          <summary>
            {s.name} · v{s.version}
          </summary>
          <Form
            initial={{ value: s.value }}
            fields={[field("value", "Configuration", "json"), reason]}
            onSave={async (o) => {
              await api("admin", { ...s, ...o });
              refresh();
            }}
          />
        </details>
      ))}
      <details>
        <summary>Accounts</summary>
        {[
          ...x.people,
          { id: "", active: true, profile: { roles: ["requester"], groups: [], modules: [] } },
        ].map((p) => (
          <details key={p.id}>
            <summary>{p.id || "New account"}</summary>
            <Form
              initial={p}
              fields={[
                field("id", "ID"),
                field("name", "Name"),
                field("email", "Email", "email"),
                field("active", "Active", "checkbox", false),
                field("password", "New password", "password", false),
                field("profile", "Access profile", "json"),
                reason,
              ]}
              onSave={async (o) => {
                await api("admin/account", { ...o, revision: p.revision });
                refresh();
              }}
            />
          </details>
        ))}
      </details>
      <details>
        <summary>Delivery and job history</summary>
        <Table
          rows={x.jobs}
          columns={{
            Job: "id",
            Type: "kind",
            Status: "state",
            Attempts: "attempts",
            Error: "error",
            Retry: (r) =>
              r.state === "failed" && (
                <Button
                  onClick={async () => {
                    await api("admin/retry", { id: r.id, reason: "Manual recovery" });
                    refresh();
                  }}
                >
                  Retry
                </Button>
              ),
          }}
        />
      </details>
    </section>
  );
}
function Audit() {
  const [q, set] = state({}),
    x = load("audit?" + new URLSearchParams(q));
  return (
    <section className="panel box">
      <h1>Audit trail</h1>
      <Form
        fields={["actor", "object", "action", "from", "to"].map((k) =>
          field(k, k, ["from", "to"].includes(k) ? "datetime-local" : "text", false),
        )}
        onSave={set}
        submit="Search"
      />
      {x?.rows ? (
        <Table
          rows={x.rows}
          columns={{
            When: (r) => date(r.at),
            Actor: "actor",
            Record: "object_id",
            Action: "action",
            Reason: "reason",
            Changes: (r) => (
              <details>
                <summary>Details</summary>
                <pre>{JSON.stringify(r, null, 2)}</pre>
              </details>
            ),
          }}
        />
      ) : (
        <Wait data={x} />
      )}
    </section>
  );
}
function App() {
  const [hash, nav] = state(location.hash),
    [version, bump] = state(0);
  effect(() => {
    window.onhashchange = () => {
      nav(location.hash);
      window.scrollTo(0, 0);
    };
  }, []);
  const info = load("info"),
    me = load(sessionStorage.desk ? "me" : null, version);
  if (!info?.org) return <Wait data={info} />;
  if (!sessionStorage.desk) return <Login info={info} />;
  if (!me?.profile) return <Wait data={me} />;
  session.user = me;
  session.zone = me.org.zone;
  document.title = me.org.name;
  document.querySelector("link[rel=icon]").href = me.org.favicon || "data:,";
  const [path, arg] = hash.slice(1).split("/"),
    refresh = () => bump((x) => x + 1);
  const createKind = ["CHG", "PRB", "AST", "CI", "KB"].includes(arg) ? arg : undefined;
  const pages = {
    customer: <Customer />,
    executive: <Executive />,
    custom: <Reports refresh={refresh} />,
    download: <Download id={arg} />,
    data: <Data />,
    create: <NewWork source={createKind ? null : arg} initial={createKind} />,
    changes: <Changes refresh={refresh} />,
    calendar: <Changes calendar refresh={refresh} />,
    flows: <Processes initial={arg} />,
    catalog: <Catalog />,
    queue: <Queue refresh={refresh} />,
    builder: <Builder refresh={refresh} />,
    new: <Incident parent={arg} />,
    record: <Record id={arg} refresh={refresh} />,
    dashboard: <Dashboard />,
    admin: <Admin refresh={refresh} />,
    audit: <Audit />,
    inbox: (
      <section className="panel box">
        <h1>Inbox</h1>
        {me.notices.map((n) => (
          <p key={n.id}>
            {date(n.created)} · {n.message}{" "}
            {n.message.startsWith("Report available ") && <Download id={n.ref} />}
          </p>
        ))}
      </section>
    ),
  };
  return (
    <div style={{ "--navy": me.org.theme }}>
      <Header demo={info.demo} path={path} arg={arg} />
      <main key={hash + version}>
        {!path || path === "home" ||
        (!has("reports") && ["dashboard", "executive", "custom"].includes(path)) ? (
          <Home />
        ) : (
          <div className="wrap content">{pages[path] || <List path={path} arg={arg} />}</div>
        )}
      </main>
      <footer>
        {me.org.zone} · {info.demo ? "Synthetic data only · " : ""}
        <button onClick={refresh}>Refresh workspace</button>
      </footer>
    </div>
  );
}
async function start() {
  const params = new URLSearchParams(location.search);
  if (params.has("code")) {
    history.replaceState({}, "", location.pathname);
    try {
      if (!sessionStorage.oidc || params.get("state") !== sessionStorage.oidc) throw Error();
      const login = await api("oidc/callback", { code: params.get("code"), state: sessionStorage.oidc });
      if (!login.token) throw Error();
      sessionStorage.desk = login.token;
      sessionStorage.removeItem("loginError");
    } catch {
      sessionStorage.loginError = "Microsoft sign-in was not authorized.";
    }
    sessionStorage.removeItem("oidc");
  }
  ReactDOM.createRoot(document.getElementById("root")).render(<App />);
}
start();
