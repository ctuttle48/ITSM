const h = React.createElement;
const { useState, useRef, useEffect } = React;

const paths = {
  search: "M17 10a7 7 0 1 1-14 0 7 7 0 0 1 14 0ZM15 15l6 6",
  arrow: "M4 12h16m-7-7 7 7-7 7",
  issue: "M12 3 1.8 20h20.4L12 3Zm0 6v4m0 3v.3",
  access: "M5 10h14v11H5zM8 10V7a4 4 0 0 1 8 0v3m-4 5v2",
  device: "M4 4h16v12H4zM2 20h20M9 10h6m-3-3v6",
  down: "M6 9l6 6 6-6",
  book: "M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14",
  ticket: "M2 5h20v5a2 2 0 0 0 0 4v5H2v-5a2 2 0 0 0 0-4V5Zm13 0v2m0 4v2m0 4v2",
  plus: "M12 4v16M4 12h16",
  close: "m6 6 12 12M18 6 6 18",
  check: "m4 12 5 5L20 6",
  sample: "m12 5 2.5 6L21 14l-6.5 2.5L12 23l-2.5-6.5L3 14l6.5-3ZM5 2v5M2.5 4.5h5"
};

function icon(name, width = 20) {
  return h("svg", { viewBox: "0 0 24 24", width, height: width, fill: "none",
    stroke: "currentColor", strokeWidth: 1.8, strokeLinecap: "round",
    strokeLinejoin: "round", "aria-hidden": true }, h("path", { d: paths[name] }));
}

const services = {
  issue: {
    title: "Report an issue", intro: "Get help with something that stopped working.",
    example: "External monitor stays blank",
    details: "My laptop screen works, but the second screen stays blank after reconnecting the dock."
  },
  access: {
    title: "Request access", intro: "Ask for access to an application or shared folder.",
    example: "Read access to the training folder",
    details: "I need to view practice materials for an upcoming training session."
  },
  device: {
    title: "Hardware & software", intro: "Request new equipment or a software installation.",
    example: "Headset for video calls",
    details: "I'd like a USB headset for online meetings at my desk."
  }
};

const guides = [
  ["How do I reset my password?", "Use the password reset option on your organization's official sign-in screen. If you're locked out, contact your internal help desk. Never share passwords or verification codes."],
  ["How do I connect to the VPN?", "Check your internet connection and open the VPN client on your managed device. Select your company profile and sign in. Only approve prompts you initiated."],
  ["How do I report a suspicious email?", "Leave links and attachments unopened. Use the report phishing option in your email client or contact your security team through a trusted channel."],
  ["What should I do if my monitor is blank?", "Check the power and cable connections, then select the correct input on your monitor. On Windows, press Windows + P and choose Extend to use a second screen."],
  ["How do I request access to a shared folder?", "Note the folder name, the level of access you need and the reason for your request. Check your team's approval process before contacting IT."],
  ["Why isn't my headset working?", "Check the microphone mute switch. In your meeting app, choose the headset for both microphone input and speaker output, then try a test call."]
];

const pages = { home: "Home", tickets: "Tickets", guides: "Knowledge base" };
const actions = { Open: "Start work", "In progress": "Mark resolved", Resolved: "Reopen ticket" };
const storageLabel = ticketStore.local ? "on this computer" : "in this browser";
const matches = (text, query) => text.toLowerCase().includes(query.trim().toLowerCase());
const formatDate = value => new Date(value).toLocaleString(undefined, {
  month: "short", day: "numeric", hour: "numeric", minute: "2-digit"
});

function Header({ page }) {
  return h("header", null, h("div", { className: "wrap bar" },
    h("a", { className: "brand", href: "#home" },
      h("img", { src: "./emprise.svg", alt: "Emprise Bank" }), h("span", null, "IT Service Center")),
    h("nav", { "aria-label": "Main" }, Object.entries(pages).map(([key, label]) =>
      h("a", { key, href: "#" + key, "aria-current": page === key ? "page" : undefined }, label))),
    h("span", { className: "demo" }, ticketStore.local ? "Local demo" : "Browser demo")));
}

function Search({ label, query, setQuery }) {
  return h("div", { className: "search" }, icon("search", 23),
    h("input", { type: "search", placeholder: label, "aria-label": label, value: query,
      onChange: e => setQuery(e.target.value) }),
    query && h("button", { className: "square", "aria-label": "Clear search",
      onClick: () => setQuery("") }, icon("close")));
}

function Articles({ rows }) {
  return h("div", { className: "panel articles" }, rows.map(([title, body]) =>
    h("details", { key: title },
      h("summary", null, icon("book"), title, icon("down", 18)), h("p", null, body))));
}

function Status({ status }) {
  return h("span", { className: "status " + status.split(" ")[0].toLowerCase() }, status);
}

function TicketRows({ rows, view }) {
  return h("div", { className: "panel tickets" }, rows.map(ticket =>
    h("button", { key: ticket.id, className: "row", onClick: () => view(ticket) },
      h("span", { className: "row-text" }, h("strong", null, ticket.subject),
        h("small", null, ticket.id, " · ", ticket.priority, " priority · ", formatDate(ticket.updated))),
      h(Status, ticket))));
}

function TicketPanel({ recent, query = "", tickets, error, refresh, open }) {
  const [filter, setFilter] = useState("All");
  if (error) return h("p", { role: "alert" }, error, " ", h("button", { onClick: refresh }, "Retry"));
  if (!tickets) return h("p", { role: "status" }, "Loading tickets…");
  if (!tickets.length) {
    return h("div", { className: "panel empty" }, icon("ticket", 36),
      h("div", null, h("strong", null, "No tickets yet"),
        h("p", null, "Try a sample request to see how it works."),
        h("button", { className: "link", onClick: () => open({ service: "issue", sample: true }) },
          "Try a sample ticket", icon("arrow", 17))));
  }
  const rows = tickets.filter(t => matches([t.id, t.subject, t.description, services[t.service].title,
    t.priority, t.status].join(" "), query));
  const shown = recent ? rows.slice(0, 3) : rows.filter(t => filter === "All" || t.status === filter);
  return h(React.Fragment, null,
    !recent && h("div", { className: "filters" }, ["All", ...Object.keys(actions)].map(status =>
      h("button", { key: status, "aria-pressed": status === filter, onClick: () => setFilter(status) },
        status, " (", rows.filter(t => status === "All" || t.status === status).length, ")"))),
    shown.length ? h(TicketRows, { rows: shown, view: ticket => open({ ticket }) }) :
      h("p", { role: "status" }, "No matching tickets. Try another search or filter."));
}

function Heading({ title, link }) {
  return h("div", { className: "heading" }, h("h2", null, title),
    link && h("a", { href: "#" + link, className: "link", "aria-label": "View all " + pages[link] },
      "View all", icon("arrow", 16)));
}

function Home({ search, panel }) {
  const query = search.query.trim();
  const cards = Object.entries(services).filter(([, item]) =>
    matches([item.title, item.intro, item.example].join(" "), query));
  const articles = guides.filter(row => matches(row.join(" "), query));
  return h(React.Fragment, null,
    h("div", { className: "hero" }, h("div", { className: "wrap" },
      h("div", null, h("h1", null, "How can we help", h("span", null, "?")),
        h(Search, { ...search, label: "Search services and help articles" })),
      h("img", { src: "./support.svg", alt: "" }))),
    h("div", { className: "wrap content" },
      !cards.length && !articles.length && h("p", { role: "status" }, "No matches. Try VPN, access or hardware. ",
        h("button", { className: "link", onClick: () => search.setQuery("") }, "Clear search")),
      cards.length > 0 && h("section", null,
        h(Heading, { title: "IT services" }),
        h("div", { className: "grid" }, cards.map(([key, item]) =>
          h("button", { key, className: "panel card", onClick: () => panel.open({ service: key }) },
            h("span", { className: "service-icon" }, icon(key, 25)), icon("arrow", 22),
            h("strong", null, item.title), item.intro)))),
      h("div", { className: query ? "" : "columns" },
        !query && h("section", null, h(Heading, { title: "Recent tickets", link: "tickets" }),
          h(TicketPanel, { ...panel, recent: true })),
        articles.length > 0 && h("section", null,
          h(Heading, { title: "Knowledge base", link: "guides" }),
          h(Articles, { rows: query ? articles : articles.slice(0, 3) })))));
}

function Dialog({ title, close, children, busy }) {
  const ref = useRef(null);
  React.useLayoutEffect(() => {
    const dialog = ref.current;
    dialog.showModal();
    return () => dialog.close();
  }, []);
  return h("dialog", { ref, "aria-labelledby": "dialog-title",
    onCancel: e => { e.preventDefault(); if (!busy) close(); } },
    h("div", { className: "heading" },
      h("h2", { id: "dialog-title" }, title),
      h("button", { className: "square", "aria-label": "Close", disabled: busy, onClick: close }, icon("close", 24))),
    children);
}

function NewTicket({ initial, save, busy, error, close }) {
  const [service, setService] = useState(initial.service);
  const [subject, setSubject] = useState(initial.sample ? services[service].example : "");
  const [description, setDescription] = useState(initial.sample ? services[service].details : "");
  function fillExample(key) {
    setSubject(services[key].example);
    setDescription(services[key].details);
  }
  function changeService(e) {
    const key = e.target.value;
    if (subject === services[service].example && description === services[service].details) {
      fillExample(key);
    }
    setService(key);
  }
  function submit(event) {
    event.preventDefault();
    const priority = new FormData(event.currentTarget).get("priority");
    save(() => ticketStore.create({ service, subject: subject.trim(), description: description.trim(), priority }));
  }
  return h(Dialog, { title: "New ticket", close, busy },
    h("p", { className: "note" }, "Demo only. Use fictional details. Tickets stay ", storageLabel,
      " and are never sent to the bank."),
    h("form", { onSubmit: submit },
      h("label", null, "Service",
        h("select", { value: service, onChange: changeService },
          Object.entries(services).map(([key, item]) => h("option", { value: key, key }, item.title)))),
      h("div", { className: "field-heading" }, h("label", { htmlFor: "subject" }, "Summary"),
        !subject && !description && h("button", { className: "link", type: "button", onClick: () => fillExample(service) },
          icon("sample", 16), "Use example")),
      h("input", { id: "subject", value: subject, required: true, maxLength: 100,
        placeholder: services[service].example, onChange: e => setSubject(e.target.value) }),
      h("label", null, "Details (optional)",
        h("textarea", { value: description, maxLength: 1000, rows: 3,
          placeholder: "What would you like help with?", onChange: e => setDescription(e.target.value) })),
      h("label", null, "Priority", h("select", { name: "priority", defaultValue: "Normal" },
        ["Low", "Normal", "High"].map(v => h("option", { key: v }, v)))),
      error && h("p", { role: "alert" }, error),
      h("div", { className: "actions" },
        h("button", { type: "button", onClick: close, disabled: busy }, "Cancel"),
        h("button", { className: "primary", type: "submit", disabled: busy || !subject.trim() },
          busy ? "Saving…" : "Create demo ticket"))));
}

function TicketDetail({ ticket, message, save, busy, error, close }) {
  return h(Dialog, { title: ticket.id, busy, close },
    message && h("p", { role: "status", className: "success" }, icon("check"), message),
    h("h3", null, ticket.subject),
    h("p", { className: "description" }, ticket.description),
    h("dl", null, [
      ["Status", h(Status, ticket)], ["Service", services[ticket.service].title],
      ["Priority", ticket.priority], ["Created", formatDate(ticket.created)], ["Updated", formatDate(ticket.updated)]
    ].map(([label, value]) => h("div", { key: label }, h("dt", null, label), h("dd", null, value)))),
    h("p", { className: "note" }, "Try the service desk role by changing the status of this demo ticket."),
    error && h("p", { role: "alert" }, error),
    h("div", { className: "actions" },
      h("button", { onClick: close, disabled: busy }, "Done"),
      h("button", { className: "primary", disabled: busy, onClick: () => save(() => ticketStore.advance(ticket)) },
        busy ? "Saving…" : actions[ticket.status])));
}

function currentPage() {
  const hash = location.hash.slice(1);
  return Object.hasOwn(pages, hash) ? hash : "home";
}

function App() {
  const [page, setPage] = useState(currentPage);
  const [query, setQuery] = useState("");
  const [tickets, setTickets] = useState(null);
  const [loadError, setLoadError] = useState("");
  const [modal, setModal] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  async function refresh() {
    try {
      const rows = await ticketStore.list();
      setTickets(rows.sort((a, b) => Date.parse(b.updated) - Date.parse(a.updated)));
      setLoadError("");
    } catch (e) {
      setLoadError(e.message);
    }
  }
  useEffect(() => {
    function navigate() {
      setPage(currentPage());
      setQuery("");
      setModal(null);
      window.scrollTo(0, 0);
      refresh();
    }
    refresh();
    window.addEventListener("hashchange", navigate);
    window.addEventListener("focus", refresh);
    return () => {
      window.removeEventListener("hashchange", navigate);
      window.removeEventListener("focus", refresh);
    };
  }, []);

  function open(value) {
    setError("");
    setModal(value);
  }
  async function save(action) {
    if (busy) return;
    setBusy(true);
    try {
      const ticket = await action();
      open({ ticket, message: modal.ticket ? "Ticket updated." : "Demo ticket created." });
      setQuery("");
      await refresh();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusy(false);
    }
  }

  const panel = { tickets, error: loadError, refresh, open };
  const search = { query, setQuery };
  const dialog = { close: () => open(null), save, error, busy };
  const articles = guides.filter(row => matches(row.join(" "), query));
  return h(React.Fragment, null,
    h(Header, { page }),
    h("main", null, page === "home" ? h(Home, { search, panel }) :
      h("div", { className: "wrap subpage" },
        h("div", { className: "heading" }, h("h1", null, pages[page]),
          page === "tickets" && h("button", { className: "primary", onClick: () => open({ service: "issue" }) },
            icon("plus"), "New ticket")),
        h(Search, { ...search, label: page === "tickets" ? "Search by ticket number or keyword" : "Search help articles" }),
        page === "tickets" ? h(TicketPanel, { ...panel, query, key: tickets?.length }) :
          articles.length ? h(Articles, { rows: articles }) : h("p", { role: "status" }, "No matching articles."))),
    modal && (modal.ticket ? h(TicketDetail, { ...dialog, ...modal }) : h(NewTicket, { ...dialog, initial: modal })),
    h("footer", null, "IT Service Center demo · Tickets stay ", storageLabel, ". No requests are sent to the bank."));
}

ReactDOM.createRoot(document.getElementById("root")).render(h(App));
