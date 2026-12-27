import { api, Button, effect, has, ref, session, state } from "./base";

export const moduleNames = {
  INC: "Incidents",
  REQ: "Requests",
  CHG: "Changes",
  PRB: "Problems",
  KB: "Knowledge",
  AST: "Assets",
  CI: "Configuration items",
};

export const canWork = (kind) => has("agent") && session.user.profile.modules?.includes(kind);
export const canCreate = (kind) =>
  canWork(kind) && session.user.modules[kind] && (!["AST", "CI"].includes(kind) || has("custodian"));

// A disabled intake form must not hide work already in the team's queue.
function navigation() {
  const me = session.user;
  const submit = has("requester") || has("agent");
  const group = (id, label, ...links) => ({ id, label, links: links.filter(Boolean) });
  const openForm = (kind, label) => canCreate(kind) && ["create/" + kind, label, "plus"];
  const list = (kind, label) => canWork(kind) && ["module/" + kind, label, "list"];
  function tickets(kind, create, title) {
    const noun = moduleNames[kind].toLowerCase();
    return group(
      kind,
      moduleNames[kind],
      list(kind, "All " + noun),
      submit && ["mine/" + kind, "My " + noun, "person"],
      submit && me.modules[kind] && [create, title, "plus"],
      submit && ["flows/" + kind, kind === "INC" ? "Incident process" : "Request process", "flow"],
    );
  }
  const changeUpdates = me.modules.CHG && ["mine/changes", "Change updates", "clock"];
  return [
    group(
      "work",
      "My work",
      ["home", "Home", "home"],
      ["mine", "My tickets", "person"],
      !canWork("CHG") && changeUpdates,
      ["list", "Workspace", "list"],
      ["CHG", "PRB", "KB", "AST", "CI"].some(canCreate) && ["create", "Create work", "plus"],
      (has("agent") || has("approve")) && ["queue", "Decisions & tasks", "check"],
      ["inbox", "Inbox", "mail"],
      ["flows", "Process flows", "flow"],
    ),
    tickets("INC", "new", "Report an issue"),
    tickets("REQ", "catalog", "Request a service"),
    canWork("CHG") &&
      group(
        "CHG",
        "Changes",
        ["changes", "Change control", "list"],
        ["calendar", "Change calendar", "calendar"],
        openForm("CHG", "New change"),
        changeUpdates,
        ["flows/CHG", "Change process", "flow"],
      ),
    group("PRB", "Problems", list("PRB", "All problems"), openForm("PRB", "New problem")),
    group(
      "KB",
      "Knowledge",
      (me.modules.KB || canWork("KB")) && ["knowledge", "Knowledge base", "book"],
      openForm("KB", "New article"),
    ),
    group(
      "AST",
      "Assets",
      list("AST", "Asset inventory"),
      list("CI", "Configuration items"),
      openForm("AST", "New asset"),
      openForm("CI", "New configuration item"),
    ),
    group(
      "reports",
      "Reporting",
      has("reports") && ["executive", "Executive dashboard", "chart"],
      has("reports") && ["dashboard", "Performance reports", "bars"],
      has("reports") && ["custom", "Custom reports", "list"],
      me.customer && ["customer", "Customer summary", "bars"],
    ),
    group(
      "admin",
      has("audit") && (has("admin") || has("data")) ? "Audit & admin" : has("audit") ? "Audit" : "Admin",
      has("audit") && ["audit", "Audit trail", "clock"],
      has("admin") && ["admin", "Administration", "settings"],
      has("admin") && ["builder", "Workflow builder", "flow"],
      has("data") && ["data", "Data management", "data"],
    ),
  ].filter((g) => g && g.links.length);
}

const icons = {
  down: "m6 9 6 6 6-6",
  menu: "M3 6h18M3 12h18M3 18h18",
  close: "m6 6 12 12M6 18 18 6",
  home: "m2 11 10-8 10 8M5 10v11h5v-7h4v7h5V10",
  person: "M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0ZM4 21v-2a8 5 0 0 1 16 0v2",
  list: "M3 5h1m4 0h13M3 12h1m4 0h13M3 19h1m4 0h13",
  plus: "M12 4v16M4 12h16",
  check: "M20 12v8H4V4h11M9 11l4 4 9-10",
  mail: "M2 5h20v14H2ZM2 6l10 7 10-7",
  flow: "M3 3h7v6H3ZM14 15h7v6h-7ZM6.5 9v9H14",
  calendar: "M3 5h18v16H3ZM3 10h18M7 3v4m10-4v4M8 15h2m4 0h2",
  clock: "M21 12a9 9 0 1 1-18 0 9 9 0 1 1 18 0ZM12 7v5l3 2",
  book: "M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14",
  chart: "M3 3v18h18M7 15l5-6 4 3 5-7",
  bars: "M4 20V10h3v10Zm7 0V4h3v16Zm7 0v-7h3v7Z",
  settings:
    "M3 6h4m4 0h10M3 18h10m4 0h4M11 6a2 2 0 1 1-4 0 2 2 0 1 1 4 0ZM17 18a2 2 0 1 1-4 0 2 2 0 1 1 4 0Z",
  data: "M4 6a8 3 0 1 0 16 0 8 3 0 1 0-16 0ZM4 6v12a8 3 0 0 0 16 0V6M4 12a8 3 0 0 0 16 0",
};
function Icon({ name }) {
  const size = name === "down" ? 14 : 17;
  return (
    <svg
      aria-hidden="true"
      width={size}
      height={size}
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      strokeWidth="1.8"
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <path d={icons[name]} />
    </svg>
  );
}

function activeSection(groups, path, arg) {
  const current = groups.find((g) => g.links.some(([to]) => to === (arg ? path + "/" + arg : path)));
  if (current) return current.id;
  if (path === "record" || (path === "create" && arg)) {
    const kind = path === "create" ? "KB" : arg?.split("-")[0];
    const id = kind === "CI" ? "AST" : kind;
    if (groups.some((g) => g.id === id)) return id;
  }
  if (path === "download") return "reports";
  return groups.find((g) => g.links.some(([to]) => to === path))?.id || "work";
}

function Section({ group, active, current, open, toggle, close }) {
  const trigger = ref(null),
    panel = ref(null);
  const focus = ref(null);
  const { id, label, links } = group;
  effect(() => {
    if (open && focus.current != null) panel.current?.children[focus.current]?.focus();
    focus.current = null;
  }, [open]);
  function keydown(e) {
    if (e.key === "Escape" && open) {
      e.stopPropagation();
      toggle(null);
      trigger.current.focus();
      return;
    }
    if (!["ArrowDown", "ArrowUp", "Home", "End"].includes(e.key)) return;
    e.preventDefault();
    const last = links.length - 1;
    const index = panel.current ? Array.from(panel.current.children).indexOf(e.target) : -1;
    const next =
      e.key === "Home"
        ? 0
        : e.key === "End"
          ? last
          : e.key === "ArrowDown"
            ? (index + 1) % links.length
            : index <= 0
              ? last
              : index - 1;
    if (open) panel.current.children[next].focus();
    else {
      focus.current = next;
      toggle(id);
    }
  }
  const selected = active === id;
  if (links.length === 1)
    return (
      <a
        className="nav-top"
        href={"#" + links[0][0]}
        onClick={close}
        aria-current={current === links[0][0] ? "page" : undefined}
        data-active={selected}
      >
        {label}
      </a>
    );
  return (
    <div className="nav-group" onKeyDown={keydown}>
      <button
        type="button"
        ref={trigger}
        className="nav-top"
        aria-expanded={open}
        data-active={selected}
        aria-controls={open ? "nav-" + id : undefined}
        onClick={() => toggle(open ? null : id)}
      >
        {label}
        <Icon name="down" />
      </button>
      {open && (
        <div id={"nav-" + id} ref={panel} className="nav-links">
          {links.map(([to, text, icon]) => (
            <a key={to} href={"#" + to} aria-current={current === to ? "page" : undefined} onClick={close}>
              <Icon name={icon} />
              {text}
            </a>
          ))}
        </div>
      )}
    </div>
  );
}

export function Header({ demo, path, arg }) {
  const me = session.user;
  const [open, toggle] = state(null),
    [expanded, expand] = state(false);
  const header = ref(null),
    menu = ref(null);
  const groups = navigation();
  const current = arg ? path + "/" + arg : path || "home";
  const active = activeSection(groups, path || "home", arg);
  function close() {
    toggle(null);
    expand(false);
  }
  effect(close, [current]);
  effect(() => {
    const outside = (e) => {
      if (!header.current?.contains(e.target)) close();
    };
    document.addEventListener("pointerdown", outside);
    return () => document.removeEventListener("pointerdown", outside);
  }, []);
  return (
    <header
      ref={header}
      className="portal-header"
      onKeyDown={(e) => {
        if (e.key !== "Escape") return;
        if (open) toggle(null);
        else if (expanded) {
          close();
          menu.current.focus();
        }
      }}
      onBlur={(e) => {
        // Moving between groups must not collapse the accordion before the next click lands.
        if (!e.relatedTarget) return;
        if (!e.currentTarget.contains(e.relatedTarget)) close();
        else if (!e.relatedTarget.closest("nav")) toggle(null);
      }}
    >
      <div className="wrap top">
        <a href="#home" className="brand" onClick={close} aria-label={me.org.name + " home"}>
          <img src={me.org.logo || "/emprise.svg"} alt="Emprise Bank" />
          <span>{me.org.name}</span>
        </a>
        <div className="tools">
          <button
            type="button"
            ref={menu}
            className="nav-toggle"
            aria-controls="primary-nav"
            aria-expanded={expanded}
            onClick={() => {
              toggle(null);
              expand(!expanded);
            }}
          >
            <Icon name={expanded ? "close" : "menu"} />
            Menu
          </button>
          {demo && <span className="demo">Training</span>}
          {me.id}
          <Button
            onClick={async () => {
              await api("logout", {});
              sessionStorage.removeItem("desk");
              if (sessionStorage.personaTest) {
                sessionStorage.removeItem("personaTest");
                history.replaceState(null, "", "#personas");
              }
              location.reload();
            }}
          >
            Sign out
          </Button>
        </div>
      </div>
      <nav id="primary-nav" className="wrap desk-nav" aria-label="Main navigation" data-expanded={expanded}>
        {groups.map((g) => (
          <Section
            key={g.id}
            group={g}
            active={active}
            current={current}
            open={open === g.id}
            toggle={toggle}
            close={close}
          />
        ))}
      </nav>
    </header>
  );
}
