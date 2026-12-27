import { api, state, has, load, Wait, Button, Form, Table, field, date, session } from "./base";

function readImage(file, set) {
  if (!file || file.size > 350000 || !["image/png", "image/jpeg"].includes(file.type)) {
    alert("Choose a PNG or JPEG under 350 KB");
    return;
  }
  const reader = new FileReader();
  reader.onload = () => set(reader.result);
  reader.readAsDataURL(file);
}
export function Branding({ settings, refresh }) {
  const row = settings.find((r) => r.name === "organization");
  const [value, set] = state(row.value);
  function update(key, v) {
    set({ ...value, [key]: v });
  }
  const [r, g, b] = value.theme
    .match(/[0-9a-f]{2}/gi)
    .map((s) => Number.parseInt(s, 16) / 255)
    .map((n) => (n <= 0.04045 ? n / 12.92 : ((n + 0.055) / 1.055) ** 2.4));
  const contrast = 1.05 / (0.2126 * r + 0.7152 * g + 0.0722 * b + 0.05);
  return (
    <details>
      <summary>Branding and preview</summary>
      <div className="panel box">
        <div className="tools">
          <label>
            Organization
            <input value={value.name} onChange={(e) => update("name", e.target.value)} />
          </label>
          <label>
            Theme
            <input type="color" value={value.theme} onChange={(e) => update("theme", e.target.value)} />
          </label>
        </div>
        {["logo", "favicon"].map((key) => (
          <label key={key}>
            {key}
            <input
              type="file"
              accept="image/png,image/jpeg"
              onChange={(e) => readImage(e.target.files[0], (v) => update(key, v))}
            />
          </label>
        ))}
        <img width="144" alt="Logo preview" src={value.logo || "/emprise.svg"} />
        <p className="note" style={{ background: value.theme, color: "white" }}>
          {value.name} · Contrast {contrast.toFixed(1)} to 1
        </p>
        <Button
          onClick={() =>
            set({
              ...row.value,
              name: "IT Service Center",
              theme: "#002d3f",
              logo: undefined,
              favicon: undefined,
            })
          }
        >
          Reset preview
        </Button>
        <Form
          fields={[field("reason", "Reason")]}
          submit="Apply branding"
          onSave={async (o) => {
            if (contrast < 4.5) throw Error("Choose a darker color for readable text");
            await api("admin", { ...row, value, ...o });
            refresh();
          }}
        />
      </div>
    </details>
  );
}
export function Controls({ data, refresh }) {
  const [preview, show] = state(),
    [result, set] = state("");
  return (
    <>
      <Branding settings={data.settings} refresh={refresh} />
      <details>
        <summary>Module controls</summary>
        <Button onClick={async () => show(await api("admin/dependencies", {}))}>Preview dependencies</Button>
        {preview && (
          <>
            <Table rows={preview.open} columns={{ Module: "kind", "Open work": "n" }} />
            <h3>Workflows</h3>
            <Table
              rows={preview.workflows}
              columns={{
                Item: "item",
                Version: "revision",
                Teams: (r) => r.tasks.map((t) => t.team).join(", "),
              }}
            />
            <h3>Schedules</h3>
            <Table rows={preview.reports} columns={{ Schedule: "name", Module: "kind" }} />
            <Form
              fields={[field("reason", "Reason")]}
              submit="Save module switches"
              onSave={async (o) => {
                const s = data.settings.find((r) => r.name === "modules");
                await api("admin", { ...s, ...o, value: preview.modules || s.value });
                refresh();
              }}
            >
              <div className="tools">
                {Object.entries(data.settings.find((r) => r.name === "modules").value).map(([k, val]) => (
                  <label key={k}>
                    <input
                      type="checkbox"
                      checked={preview.modules?.[k] ?? val}
                      onChange={(e) =>
                        show({
                          ...preview,
                          modules: {
                            ...data.settings.find((r) => r.name === "modules").value,
                            ...preview.modules,
                            [k]: e.target.checked,
                          },
                        })
                      }
                    />
                    {k}
                  </label>
                ))}
              </div>
            </Form>
          </>
        )}
      </details>
      <details>
        <summary>Connection tests and failed events</summary>
        <div className="tools">
          {["rest", "inbound", "monitoring", "entra"].map((k) => (
            <Button key={k} onClick={async () => set((await api("admin/test", { channel: k })).result)}>
              Check {k}
            </Button>
          ))}
        </div>
        <p role="status">{result}</p>
        {data.events
          .filter((x) => x.outcome === "failed")
          .map((x) => (
            <Button
              key={x.event}
              onClick={async () => {
                await api("admin/replay", { channel: x.channel, event: x.event, reason: "Operator retry" });
                refresh();
              }}
            >
              Replay {x.channel} · {x.event}
            </Button>
          ))}
      </details>
      <details>
        <summary>Worker health and delivery attempts</summary>
        <Table
          rows={data.health}
          columns={{
            Process: "service",
            Heartbeat: (r) => date(r.checked),
            Status: (r) => (Date.now() - new Date(r.checked) < 90000 ? "Available" : "Overdue"),
          }}
        />
        <Table
          rows={data.delivery}
          columns={{
            At: (r) => date(r.at),
            Job: "job",
            Type: "kind",
            Recipient: "recipient",
            Attempt: "attempt",
            Result: "outcome",
          }}
        />
      </details>
    </>
  );
}
export function Customer() {
  const x = load("reports/customer");
  if (!x?.groups) return <Wait data={x} />;
  return (
    <section className="panel box">
      <h1>Customer summary</h1>
      <p>{x.total} authorized tickets</p>
      <Table rows={Object.entries(x.groups)} columns={{ Status: (r) => r[0], Count: (r) => r[1] }} />
    </section>
  );
}
