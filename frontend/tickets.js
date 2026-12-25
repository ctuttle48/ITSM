// The Pages demo never contacts the Java server or an external help desk.
const ticketStore = (() => {
  const local = ["127.0.0.1", "localhost"].includes(location.hostname);
  const key = "itsm-demo.tickets.v1";
  const nextStatus = { Open: "In progress", "In progress": "Resolved", Resolved: "Open" };

  async function api(path = "", fields) {
    let response;
    try {
      response = await fetch("./api/tickets" + path, fields ? {
        method: "POST",
        headers: { "X-ITSM-Demo": "1" },
        body: new URLSearchParams(fields)
      } : { cache: "no-store" });
    } catch {
      throw new Error("The local preview is offline. Reopen start.cmd and try again.");
    }
    const result = await response.json();
    if (!response.ok) throw new Error(result.error || "Could not update the ticket.");
    return result;
  }

  function read() {
    try {
      const rows = JSON.parse(localStorage.getItem(key) || "[]");
      if (!Array.isArray(rows) || !rows.every(t =>
        t && /^IT-\d+$/.test(t.id) && Object.hasOwn(nextStatus, t.status) &&
        ["issue", "access", "device"].includes(t.service) &&
        [t.subject, t.description, t.priority, t.created, t.updated].every(v => typeof v === "string")
      )) throw new Error();
      return rows;
    } catch {
      throw new Error("Can't read the demo tickets in this browser. Check your site storage settings.");
    }
  }

  function write(rows, ticket) {
    try {
      localStorage.setItem(key, JSON.stringify(rows));
    } catch {
      throw new Error("Couldn't save this demo ticket. Check your browser's storage settings.");
    }
    return ticket;
  }

  async function create(fields) {
    if (local) return api("", fields);
    const rows = read();
    const now = new Date().toISOString();
    const id = "IT-" + (rows.reduce((last, t) => Math.max(last, Number(t.id.slice(3))), 1000) + 1);
    const ticket = { ...fields, id, status: "Open", created: now, updated: now };
    return write([...rows, ticket], ticket);
  }

  async function advance(ticket) {
    const status = nextStatus[ticket.status];
    if (local) return api("/" + ticket.id + "/status", { status });
    const rows = read();
    const current = rows.find(row => row.id === ticket.id);
    if (current?.status !== ticket.status) {
      throw new Error("This ticket changed. Refresh to see its current status.");
    }
    current.status = status;
    current.updated = new Date().toISOString();
    return write(rows, current);
  }

  return { local, list: async () => local ? api() : read(), create, advance };
})();
