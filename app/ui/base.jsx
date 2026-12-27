export const { useState: state, useEffect: effect, useRef: ref } = React;
export const session = { user: {}, zone: "America/Chicago" };
export const has = (role) => session.user.profile?.roles.includes(role);
export const uid = () => crypto.randomUUID();
export const date = (value) =>
  value
    ? new Date(value).toLocaleString(undefined, {
        timeZone: session.zone,
        dateStyle: "medium",
        timeStyle: "short",
      })
    : "—";
export const monthTitle = (month) =>
  new Date(month + "-01T12:00:00Z").toLocaleString("en-US", {
    month: "long",
    year: "numeric",
    timeZone: "UTC",
  });
export const duration = (n) => Math.floor(n / 3600) + "h " + Math.floor((n % 3600) / 60) + "m";
export const go = (path) => {
  location.hash = path;
};
export async function api(path, body, key, download) {
  const headers = { Authorization: "Bearer " + (sessionStorage.desk || "") };
  if (body) headers["Content-Type"] = "application/json";
  if (key) headers["Idempotency-Key"] = key;
  const res = await fetch("/api/v1/" + path, {
    method: body ? "POST" : "GET",
    headers,
    body: body ? JSON.stringify(body) : undefined,
  });
  if (res.status === 401 && path !== "login") {
    sessionStorage.removeItem("desk");
    location.reload();
  }
  if (!res.ok) throw Error((await res.json()).error);
  if (download) {
    const link = document.createElement("a");
    link.href = URL.createObjectURL(await res.blob());
    link.download = download;
    link.click();
    setTimeout(() => URL.revokeObjectURL(link.href), 3000);
    return;
  }
  return res.json();
}
export function load(path, version = 0) {
  const [value, set] = state(null);
  effect(() => {
    let live = true;
    if (path !== "me") set(null);
    if (path)
      api(path)
        .then((r) => live && set(r))
        .catch((e) => live && set({ error: e.message }));
    return () => {
      live = false;
    };
  }, [path, version]);
  return value;
}
export function Wait({ data }) {
  return <p role="status">{data?.error || "Loading…"}</p>;
}
export function Button({ children, onClick, primary = false }) {
  const [busy, set] = state(false),
    [err, error] = state("");
  return (
    <>
      <button
        type="button"
        className={primary ? "primary" : "plain"}
        disabled={busy}
        onClick={async () => {
          set(true);
          error("");
          try {
            await onClick();
          } catch (e) {
            error(e.message);
          } finally {
            set(false);
          }
        }}
      >
        {children}
      </button>
      {err && <p role="alert">{err}</p>}
    </>
  );
}
export async function fileValue(file) {
  if (!file?.size) return;
  const data = await new Promise((ok, no) => {
    let r = new FileReader();
    r.onload = () => ok(r.result);
    r.onerror = no;
    r.readAsDataURL(file);
  });
  return { name: file.name, content: data.split(",")[1] };
}
export function Form({
  fields = [],
  initial = {},
  onChange,
  draft = false,
  submit = "Save",
  onSave,
  children,
}) {
  const [busy, set] = state(false),
    [error, fail] = state("");
  const [values, change] = state(initial);
  const key = ref(uid());
  const active = fields.filter((f) => f && (!f.when || values[f.when] === f.equals));
  return (
    <form
      onSubmit={async (e) => {
        e.preventDefault();
        if (busy) return;
        set(true);
        fail("");
        try {
          const raw = new FormData(e.target),
            o = {};
          for (let f of active) {
            const v = raw.get(f.name);
            if (f.type === "checkbox") o[f.name] = !!v;
            else if (f.type === "file") {
              if (v.size) o[f.name] = await fileValue(v);
            } else if (v)
              o[f.name] =
                f.type === "json"
                  ? JSON.parse(v)
                  : f.type === "datetime-local"
                    ? new Date(v).toISOString()
                    : f.type === "number"
                      ? Number(v)
                      : v;
          }
          await onSave(o, key.current, e.nativeEvent.submitter?.name === "draft");
          key.current = uid();
        } catch (ex) {
          fail(ex.message);
        } finally {
          set(false);
        }
      }}
    >
      {active.map((f) => {
        const { name, label = name, type = "text", options, required = true } = f,
          val = values[name] ?? f.value ?? "";
        const props = {
          name,
          required,
          onChange: (e) => {
            const next = { ...values, [name]: type === "checkbox" ? e.target.checked : e.target.value };
            change(next);
            onChange?.(next);
          },
        };
        return (
          <label key={name}>
            {label}
            {required ? " *" : ""}
            {options ? (
              <select {...props} value={val}>
                <option value="">Select…</option>
                {options.map((x) => (
                  <option key={x.id ?? x} value={x.id ?? x}>
                    {x.name ?? x}
                  </option>
                ))}
              </select>
            ) : ["textarea", "json"].includes(type) ? (
              <textarea
                {...props}
                rows={type === "json" ? 12 : 3}
                value={typeof val === "object" ? JSON.stringify(val, null, 2) : val}
              />
            ) : type === "checkbox" ? (
              <input {...props} type="checkbox" checked={!!val} />
            ) : type === "file" ? (
              <input {...props} type="file" accept=".png,.jpg,.pdf,.txt" />
            ) : (
              <input {...props} type={type} value={val} min={f.min} max={f.max} pattern={f.pattern} />
            )}
          </label>
        );
      })}
      {children}
      {error && <p role="alert">{error}</p>}
      <button className="primary" disabled={busy}>
        {busy ? "Saving…" : submit}
      </button>{" "}
      {draft && (
        <button type="submit" name="draft" formNoValidate className="plain" disabled={busy}>
          Save draft
        </button>
      )}
    </form>
  );
}
export const field = (name, label, type = "text", required = true) => ({ name, label, type, required });
export const choice = (name, label, options, value) => ({ name, label, options, value });
export function Dialog({ title, children, close }) {
  const el = ref();
  effect(() => {
    let e = el.current;
    e.showModal();
    return () => e.close();
  }, []);
  return (
    <dialog ref={el} onCancel={close} aria-label={title}>
      <div className="heading">
        <h2>{title}</h2>
        <button aria-label="Close" onClick={close}>
          ✕
        </button>
      </div>
      {children}
    </dialog>
  );
}
export function Table({ rows, columns }) {
  if (!rows?.length) return <p className="quiet">No matching records.</p>;
  return (
    <div className="scroll">
      <table>
        <thead>
          <tr>
            {Object.keys(columns).map((k) => (
              <th key={k}>{k}</th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, i) => (
            <tr key={i}>
              {Object.entries(columns).map(([key, col]) => (
                <td key={key}>{typeof col === "function" ? col(row) : row[col]}</td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
export const recordLink = (id) => (
  <a className="link" key={id} href={"#record/" + id}>
    {id}
  </a>
);
export const reportSource = (id) => has("agent") ? recordLink(id) : <span key={id}>{id}</span>;
export const cards = {
  INC: "Incident",
  REQ: "Request",
  CHG: "Change",
  PRB: "Problem",
  KB: "Knowledge",
  AST: "Asset",
  CI: "Configuration item",
};
export function Rows({ rows, status }) {
  return (
    <Table
      rows={rows}
      columns={{
        ID: (r) => recordLink(r.id),
        Summary: "title",
        Status: status || ((r) => <span className="status open">{r.state}</span>),
        Owner: (r) => r.owner || r.team,
        Priority: "priority",
        Updated: (r) => date(r.updated),
      }}
    />
  );
}
