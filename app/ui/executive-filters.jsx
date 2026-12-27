import { state, ref, effect } from "./base";

function ItemPicker({ items, value, onPick }) {
  const [search, type] = state(null),
    [index, highlight] = state(0);
  const list = ref(null);
  const selected = items.find((item) => item.id === value);
  const name = (item) => item.id + " · " + item.title;
  const open = search !== null;
  const needle = (search || "").trim().toLowerCase();
  const matches = open
    ? items.filter((item) => [item.id, item.title, item.tag].join(" ").toLowerCase().includes(needle))
    : [];
  const options = needle ? matches : [{ id: "", title: "All CIs and assets" }, ...matches];
  const active = Math.min(index, options.length - 1);
  function change(text) {
    type(text);
    highlight(0);
  }
  function choose(id) {
    change(null);
    onPick(id);
  }
  effect(() => {
    if (open) list.current?.children[active]?.scrollIntoView({ block: "nearest" });
  }, [open, active]);
  return (
    <div className="item-picker">
      <label htmlFor="executive-item">Affected CI or asset</label>
      <input
        id="executive-item"
        name="ci"
        role="combobox"
        autoComplete="off"
        aria-expanded={open}
        aria-autocomplete="list"
        aria-controls={open ? "item-options" : undefined}
        aria-activedescendant={open && active >= 0 ? "item-option-" + active : undefined}
        placeholder={open ? "Search by name, ID or tag" : "All CIs and assets"}
        value={open ? search : selected ? name(selected) : value}
        title={selected ? name(selected) : undefined}
        onFocus={() => change("")}
        onClick={() => {
          if (!open) change("");
        }}
        onBlur={() => change(null)}
        onChange={(e) => change(e.target.value)}
        onKeyDown={(e) => {
          if (e.key === "Escape") {
            change(null);
            return;
          }
          if (e.key === "Enter" && open && active >= 0) {
            e.preventDefault();
            choose(options[active].id);
            return;
          }
          if (["ArrowDown", "ArrowUp"].includes(e.key)) {
            e.preventDefault();
            if (!open) change("");
            else
              highlight(Math.max(0, Math.min(options.length - 1, active + (e.key === "ArrowDown" ? 1 : -1))));
          }
        }}
      />
      {value && !open && (
        <button
          className="item-clear"
          aria-label="Clear CI or asset"
          onMouseDown={(e) => e.preventDefault()}
          onClick={() => choose("")}
        >
          ×
        </button>
      )}
      {open && (
        <div
          className="item-options"
          ref={list}
          role="listbox"
          id="item-options"
          aria-label="Configuration items and assets"
        >
          {options.map((item, i) => (
            <div
              role="option"
              key={item.id}
              id={"item-option-" + i}
              aria-selected={value === item.id}
              className={active === i ? "highlight" : ""}
              onMouseDown={(e) => e.preventDefault()}
              onClick={() => choose(item.id)}
            >
              {item.id && (
                <strong>
                  {item.id}
                  {item.tag && !item.title.includes(item.tag) ? " · " + item.tag : ""}{" "}
                </strong>
              )}
              {item.title}
            </div>
          ))}
          {!options.length && <div role="status">No matching CIs or assets</div>}
        </div>
      )}
    </div>
  );
}

export function ExecutiveFilters({ kind, options, filters, onChange }) {
  const levels = ["High", "Medium", "Low"];
  const fields = {
    INC: ["impact", "Impact", "All impacts", levels],
    CHG: ["risk", "Risk", "All risks", levels],
    REQ: ["priority", "Priority", "All priorities", ["P1", "P2", "P3", "P4"]],
  };
  function update(field, value) {
    const next = { ...filters };
    if (value) next[field] = value;
    else delete next[field];
    onChange(next);
  }
  function choice(key, label, all, values) {
    return (
      <label>
        {label}
        <select name={key} value={filters[key] || ""} onChange={(e) => update(key, e.target.value)}>
          <option value="">{all}</option>
          {values.map((v) => (
            <option key={v}>{v}</option>
          ))}
        </select>
      </label>
    );
  }
  return (
    <div className="executive-filters" role="group" aria-label="Report filters">
      {choice(...fields[kind])}
      {kind !== "REQ" && (
        <ItemPicker items={options.items} value={filters.ci || ""} onPick={(id) => update("ci", id)} />
      )}
      {choice("team", "Assigned team", "All teams", options.teams)}
      <button className="link" disabled={!Object.keys(filters).length} onClick={() => onChange({})}>
        Clear filters
      </button>
    </div>
  );
}
