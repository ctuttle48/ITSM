import { chromium } from "playwright-core";
import assert from "node:assert/strict";
import { readFile } from "node:fs/promises";
const base = process.env.DESK_TEST_URL || "http://127.0.0.1:8091/";
assert.equal(new URL(base).hostname, "127.0.0.1");
assert.equal((await (await fetch(base + "api/v1/info")).json()).demo, true);
const browser = await chromium.launch({
  headless: true,
  ...(process.env.CHROME_PATH ? { executablePath: process.env.CHROME_PATH } : { channel: "chrome" }),
});
const errors = [];
let page;
async function signIn(name) {
  page = await browser.newPage();
  page.setDefaultTimeout(6000);
  page.on("pageerror", (e) => errors.push(e.message));
  await page.goto(base);
  await page.getByRole("button", { name: new RegExp("^" + name) }).click();
  await page.getByText("Sign out", { exact: true }).waitFor();
}
const txt = (t) => page.getByText(t, { exact: true });
const button = (t) => page.getByRole("button", { name: t, exact: true }).click();
async function nav(group, destination) {
  const menu = page.getByRole("button", { name: "Menu", exact: true });
  if ((await menu.isVisible()) && (await menu.getAttribute("aria-expanded")) === "false") await menu.click();
  const bar = page.getByRole("navigation", { name: "Main navigation" });
  if (destination) {
    const trigger = bar.getByRole("button", { name: group, exact: true });
    await trigger.click();
    assert.equal(await trigger.getAttribute("aria-expanded"), "true");
  }
  await bar.getByRole("link", { name: destination || group, exact: true }).click();
  await bar.locator(".nav-links").waitFor({ state: "detached" });
  if (await menu.isVisible()) await bar.waitFor({ state: "hidden" });
}
async function fill(values, where = page) {
  for (const [name, v] of Object.entries(values)) {
    let field = where.locator('[name="' + name + '"]');
    if (await field.evaluate((x) => x.tagName === "SELECT")) await field.selectOption(v);
    else await field.fill(v);
  }
}
async function call(path, body) {
  return page.evaluate(
    async ({ path, body }) => {
      const response = await fetch("/api/v1/" + path, {
        method: body ? "POST" : "GET",
        headers: {
          Authorization: "Bearer " + sessionStorage.desk,
          "Content-Type": "application/json",
          "Idempotency-Key": crypto.randomUUID(),
        },
        body: body ? JSON.stringify(body) : undefined,
      });
      return { status: response.status, data: await response.json() };
    },
    { path, body },
  );
}
async function record(id) {
  await page.goto(base + "#record/" + id);
  await page.waitForFunction((id) => document.querySelector("main .tools")?.innerText.includes(id), id);
}
const run = Date.now().toString();
try {
  await signIn("Alex");
  const alex = page;
  await page.setViewportSize({ width: 380, height: 810 });
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  await button("Menu");
  const mobileNav = page.getByRole("navigation", { name: "Main navigation" });
  assert.deepEqual(await mobileNav.locator(".nav-top").allTextContents(), [
    "My work",
    "Incidents",
    "Requests",
    "Knowledge",
  ]);
  await button("My work");
  await button("Requests");
  await mobileNav.getByRole("link", { name: "My requests" }).waitFor();
  assert.equal(await mobileNav.locator(".nav-links").count(), 1);
  await page.keyboard.press("Escape");
  await page.keyboard.press("Escape");
  await mobileNav.waitFor({ state: "hidden" });
  await nav("Knowledge");
  await txt("How do I connect to the VPN?").waitFor();
  assert.equal(await txt("Internal triage procedure").count(), 0);
  await nav("My work", "Home");
  await page.getByText("Report an issue", { exact: false }).click();
  await fill({
    title: "Synthetic outage " + run,
    description: "Training incident",
    service: "Network",
    impact: "High",
    urgency: "High",
  });
  await button("Report issue");
  await txt("Service levels").waitFor();
  await page.locator(".journey [aria-current=step]").filter({ hasText: "New" }).waitFor();
  const inc = page.url().split("/").at(-1);
  await page
    .locator("input[type=file]")
    .setInputFiles({ name: "sample.txt", mimeType: "text/plain", buffer: Buffer.from("Recovery check") });
  await fill({ text: "Reproduction details" });
  await button("Send");
  await txt("sample.txt").waitFor();
  await nav("Incidents", "My incidents");
  await page.getByRole("heading", { name: "My incidents" }).waitFor();
  await page
    .locator('main a[href="#record/' + inc + '"]')
    .first()
    .click();
  await txt("Service levels").waitFor();
  await signIn("Sam");
  const sam = page;
  await recordDenied();
  async function recordDenied() {
    await page.goto(base + "#record/" + inc);
    await txt("Access denied").waitFor();
    assert.equal((await call("records/" + inc)).status, 403);
  }
  await signIn("Jordan");
  const tech = page;
  const bar = page.getByRole("navigation", { name: "Main navigation" });
  assert.equal(await bar.locator(".nav-top").count(), 8);
  assert.equal(await bar.getByText("Audit & admin").count(), 0);
  const reports = bar.getByRole("button", { name: "Reporting", exact: true });
  await reports.press("ArrowDown");
  await bar.locator('.nav-links a[href="#executive"]:focus').waitFor();
  await page.keyboard.press("End");
  await bar.locator('.nav-links a[href="#custom"]:focus').waitFor();
  await page.keyboard.press("Escape");
  assert(await reports.evaluate((el) => el === document.activeElement));
  await nav("Problems", "New problem");
  await page.locator("main [name=impact]").waitFor();
  await nav("Incidents", "All incidents");
  await page.getByRole("heading", { name: "Incidents", exact: true }).waitFor();
  await page
    .locator('main a[href="#record/' + inc + '"]')
    .first()
    .click();
  await txt("Service levels").waitFor();
  assert.equal(await bar.locator("[data-active=true]").innerText(), "Incidents");
  console.log("PASS role-based menu, mobile switching, keyboard use, new problem and incident lists");
  await button("Claim");
  await button("Start work");
  await button("Resolve").then(() => button("Close"));
  await fill({ text: "Investigating" });
  await button("Send");
  await page
    .locator("p")
    .getByText("Investigating", { exact: true })
    .or(page.locator(".note p").filter({ hasText: "Investigating" }))
    .first()
    .waitFor();
  await button("Resolve");
  await fill({ code: "Restored", resolution: "Link repaired" });
  await page.locator("dialog button.primary").click();
  await page.locator(".tools .status").filter({ hasText: "Resolved" }).waitFor();
  page = alex;
  await page.reload();
  await button("Confirm and close");
  await page.locator(".tools .status").filter({ hasText: "Closed" }).waitFor();
  await fill({ score: "5" });
  await button("Send rating");
  await page.locator("[name=score]").waitFor({ state: "detached" });
  page = tech;
  await nav("Reporting", "Performance reports");
  await page.locator(".barlink").first().click();
  await page
    .locator('a[href="#record/' + inc + '"]')
    .first()
    .waitFor();
  await page.keyboard.press("Escape");
  console.log("PASS M1 outage, protected browser route, file, response, confirmation, chart drill-through");
  await signIn("Riley");
  const admin = page;
  await nav("Audit & admin", "Workflow builder");
  await page.getByLabel("Version", { exact: true }).selectOption({ label: "onboarding · v1 · Published" });
  await page.getByLabel("Item key", { exact: true }).fill("orientation-" + run);
  await page.getByLabel("Item name", { exact: true }).fill("Orientation " + run);
  await fill({ mode: "publish", reason: "Practice onboarding" });
  await page.locator("form").last().locator("button.primary").click();
  await page
    .locator("[aria-label=Version] option")
    .filter({ hasText: "orientation-" + run })
    .first()
    .waitFor({ state: "attached" });
  page = alex;
  await nav("My work", "Home");
  await page.getByText("Request a service", { exact: false }).click();
  await button("Laptop");
  await fill({ delivery: "Ship" });
  assert.equal(await page.locator("[name=address]").getAttribute("required"), "");
  await fill({ delivery: "Pickup" });
  assert.equal(await page.locator("[name=address]").count(), 0);
  await button("Orientation " + run);
  await fill({ start: "2027-02-01", manager: "manager", department: "Operations" });
  await button("Submit request");
  await page.locator(".tools .status").filter({ hasText: "Awaiting approval" }).waitFor();
  const req = page.url().split("/").at(-1);
  await signIn("Casey");
  await nav("My work", "Decisions & tasks");
  await page.locator("article").filter({ hasText: req }).waitFor();
  const delegation = page.locator("details").filter({ hasText: "Delegate my decisions" });
  await delegation.locator("summary").click();
  const localTime = (offset) => {
    const date = new Date(Date.now() + offset);
    return new Date(date.getTime() - date.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
  };
  await fill({
    substitute: "reviewer",
    starts: localTime(-86400000),
    ends: localTime(86400000),
    reason: "Coverage during leave",
  }, delegation);
  const saved = page.waitForResponse((r) => r.url().endsWith("/catalog/delegate"));
  await delegation.locator("button.primary").click();
  assert.equal((await saved).status(), 200);
  const manager = page;
  await signIn("Change reviewer");
  await nav("My work", "Decisions & tasks");
  const decision = page.locator("article").filter({ hasText: req });
  await fill({ decision: "Approve", reason: "Authorized" }, decision);
  await decision.locator("button.primary").click();
  await decision.waitFor({ state: "detached" });
  page = manager;
  assert.equal((await call("records/" + req)).status, 403);
  async function processTask(name, team) {
    const task = page.locator("details").filter({ hasText: req + " · " + name + " ·" });
    await task.locator("summary").click();
    if (team) await fill({ status: "Reassign", team, reason: "Local delivery" }, task);
    const title = await task.locator("summary").innerText();
    await task.locator("button.primary").click();
    await txt(title).waitFor({ state: "detached" });
  }
  page = tech;
  await nav("My work", "Decisions & tasks");
  await processTask("Set up account", "Facilities");
  await signIn("Taylor");
  await nav("My work", "Decisions & tasks");
  await processTask("Set up account");
  await processTask("Prepare badge");
  page = tech;
  await record(req);
  await button("Mark fulfilled");
  await fill({ resolution: "Two tasks complete" });
  await page.locator("dialog button.primary").click();
  await page.locator(".tools .status").filter({ hasText: "Fulfilled" }).waitFor();
  console.log("PASS M2 published workflow, conditional field, decision and two teams");
  const add = async (data) => {
    let res = await call("records", {
      team: "IT",
      service: "Network",
      title: "Test " + data.kind + " " + run,
      ...data,
    });
    assert.equal(res.status, 200, JSON.stringify(res.data));
    return res.data.id;
  };
  const step = async (id, action, values = {}) => {
    const { data } = await call("records/" + id);
    const result = await call("records/" + id, { version: data.version, action, ...values });
    assert.equal(result.status, 200, JSON.stringify(result.data));
  };
  const server = await add({
    kind: "AST",
    type: "Server",
    class: "Hardware",
    location: "HQ",
    tag: "Server-" + run,
    criticality: "High",
  });
  const app = await add({ kind: "CI", type: "Application", criticality: "High" });
  const service = await add({ kind: "CI", type: "Business service", criticality: "High" });
  for (const [a, b, relation] of [
    [inc, server, "affects"],
    [server, app, "runs on"],
    [app, service, "supports"],
  ])
    await step(a, "link", { target: b, relation });
  await nav("Assets", "Configuration items");
  await page.locator('main a[href="#record/' + app + '"]').waitFor();
  assert.equal(await page.locator('main a[href="#record/' + server + '"]').count(), 0);
  await nav("Assets", "Asset inventory");
  await page.locator('main a[href="#record/' + server + '"]').click();
  await txt("Record fields and dependencies").click();
  await txt(service).waitFor();
  const now = Date.now();
  const chg = await add({
    kind: "CHG",
    asset: server,
    type: "Normal",
    risk: "Medium",
    impact: "Sample interruption",
    implementer: "tech",
    validator: "reviewer",
    test: "Passed",
    steps: "Internal implementation notes",
    rollback: "Internal rollback plan",
    start: new Date(now).toISOString(),
    end: new Date(now + 25 * 3600000).toISOString(),
    success: "Service available",
  });
  await step(chg, "assess");
  await step(chg, "route");
  await signIn("Morgan");
  await nav("Changes", "Change control");
  await page.locator(".change-name").filter({ hasText: chg }).waitFor();
  await button("Decide");
  await page.locator("dialog .change-plan").filter({ hasText: "Internal rollback plan" }).waitFor();
  await fill({ decision: "Approve", reason: "Maintenance reviewed" }, page.locator("dialog"));
  await button("Record decision");
  await page.locator("dialog").waitFor({ state: "detached" });
  await page.locator(".wf-status").filter({ hasText: "Approved" }).waitFor();
  page = tech;
  const changePath = "records/" + chg;
  const { version } = (await call(changePath)).data;
  const schedule = () => call(changePath, { version, action: "schedule" });
  const attempts = await Promise.all([schedule(), schedule()]);
  assert.deepEqual(attempts.map((r) => r.status).sort(), [200, 409]);
  assert.equal((await call(changePath)).data.version, version + 1);
  await record(chg);
  await page.locator("summary").filter({ hasText: "Requester updates" }).click();
  const sharing = page.locator("details").filter({ hasText: "Requester updates" }).first();
  await fill({ ticket: inc, reason: "Track fix" }, sharing);
  await button("Share progress");
  await page.locator("summary").filter({ hasText: "Requester updates · 1" }).waitFor();
  await nav("Changes", "Change calendar");
  await txt("Change calendar").waitFor();
  await page.locator('.day-cell[aria-current="date"] .cal-item').first().waitFor();
  await page.locator('.day-cell[aria-current="date"]').click();
  await page.locator(".change-name").filter({ hasText: chg }).waitFor();
  await button("Next month");
  await button("Previous month");
  await button("Agenda");
  await page.locator(".change-name").filter({ hasText: chg }).waitFor();
  page = alex;
  await nav("My work", "My tickets");
  await page.locator(".ticket-progress .ticket-steps").first().waitFor();
  await page.locator('a[href="#mine/changes"]').click();
  await page.locator(".shared-change").filter({ hasText: chg }).waitFor();
  assert.equal((await call("records/" + chg)).status, 403);
  assert.equal((await call("calendar")).status, 403);
  assert(!JSON.stringify((await call("progress")).data).includes("Internal"));
  await page.locator(".shared-change .current").filter({ hasText: "Scheduled" }).waitFor();
  await page.locator('.shared-change a[href="#flows/CHG"]').click();
  await txt("Change lifecycle").waitFor();
  await page.locator(".process-line button").filter({ hasText: "Validation" }).click();
  await page.locator(".stage-fact").filter({ hasText: "independent validator" }).waitFor();
  assert(await page.evaluate(() => document.documentElement.scrollWidth <= innerWidth));
  page = tech;
  console.log("PASS M3 CMDB, approval, month and agenda, shared milestones and process diagrams");
  await nav("Reporting", "Executive dashboard");
  await txt("Executive dashboard").waitFor();
  await page.locator(".scope-summary").filter({ hasText: "All incidents" }).waitFor();
  const execFilter = async (key, value, apply) => {
    const [response] = await Promise.all([
      page.waitForResponse((r) => {
        const url = new URL(r.url());
        return url.pathname.endsWith("/executive") && url.searchParams.get(key) === value;
      }),
      apply(),
    ]);
    assert.equal(response.status(), 200);
    const report = await response.json();
    await page.locator(".scope-summary").waitFor();
    return report;
  };
  const impact = page.getByRole("combobox", { name: "Impact", exact: true });
  const assigned = page.getByRole("combobox", { name: "Assigned team", exact: true });
  const item = page.getByRole("combobox", { name: "Affected CI or asset" });
  const incTeam = (await call("records/" + inc)).data.team;
  await execFilter("impact", "Low", () => impact.selectOption("Low"));
  await txt("No matching records opened in this period.").waitFor();
  await execFilter("impact", "High", () => impact.selectOption("High"));
  await execFilter("team", incTeam, () => assigned.selectOption(incTeam));
  await item.fill("Server-" + run);
  await page.getByRole("option", { name: new RegExp(server) }).waitFor();
  const matched = await execFilter("ci", server, () => item.press("Enter"));
  assert.deepEqual(
    matched.workflows.map((r) => r.id),
    [inc],
  );
  assert(matched.rows.every((r) => r.kind === "INC"));
  assert(matched.rows.some((r) => r.months.some((m) => m.members.some((o) => o.id === inc))));
  await button("View records →");
  await page.locator(".cohort a").filter({ hasText: inc }).waitFor();
  await page.locator(".cohort a").filter({ hasText: server }).waitFor();
  const [filteredFile] = await Promise.all([page.waitForEvent("download"), button("Export CSV")]);
  const filteredCsv = await readFile(await filteredFile.path(), "utf8");
  assert.equal(filteredCsv.trim().split(/\r?\n/).length, 2);
  assert(filteredCsv.includes(inc));
  await execFilter("kind", null, () => button("Clear filters"));
  assert.equal(await impact.inputValue(), "");
  assert.equal(await assigned.inputValue(), "");
  assert.equal(await item.inputValue(), "");
  await page.getByRole("button", { name: /^Requests ·/ }).click();
  await page.getByRole("combobox", { name: "Priority", exact: true }).waitFor();
  console.log("PASS executive impact, assigned team, affected asset, KPI membership, export and reset");
  await page.getByRole("button", { name: /^Changes ·/ }).click();
  await page.locator(".stage-totals button").filter({ hasText: "Scheduled" }).click();
  await page.locator(".cohort a").filter({ hasText: chg }).waitFor();
  await page.getByRole("button", { name: /^Incidents ·/ }).click();
  await page.locator(".plot-mark").first().waitFor();
  await button("Bars");
  await page.locator(".plot-mark rect").first().click();
  await page.locator("dialog").waitFor();
  await page.keyboard.press("Escape");
  await page.locator(".spark button").first().click();
  await page.locator("dialog").waitFor();
  await page.keyboard.press("Escape");
  await txt("Accessible monthly values").waitFor();
  await nav("Reporting", "Performance reports");
  await txt("Monthly activity").waitFor();
  await page.locator(".chart-pair .plot-mark").first().press("Enter");
  await page.locator("dialog").waitFor();
  await page.keyboard.press("Escape");
  await nav("Reporting", "Custom reports");
  await txt("Custom reports").waitFor();
  await fill({ name: "Monthly", chart: "Bars", aggregate: "Distinct owners", output: "Summary" });
  await button("Save");
  await page.locator(".h-bars > div").first().waitFor();
  const [download] = await Promise.all([page.waitForEvent("download"), button("Export CSV")]);
  assert.equal(await download.failure(), null);
  await fill({ chart: "Line" });
  await button("Save");
  await page.locator(".plot-value circle").first().waitFor();
  for (const [section, label, field] of [
    ["Changes", "New change", "rollback"],
    ["Assets", "New asset", "tag"],
    ["Assets", "New configuration item", "criticality"],
    ["Knowledge", "New article", "article"],
  ]) {
    await nav(section, label);
    await page.getByRole("heading", { name: label, exact: true }).waitFor();
    await page.locator('main [name="' + field + '"]').waitFor();
  }
  const title = "Navigation draft " + run;
  await fill({ title, team: "IT", service: "Network", article: "Sample instructions", audience: "All" });
  await button("Create Knowledge");
  await page.getByRole("heading", { name: title }).waitFor();
  assert.match(page.url(), /#record\/KB-/);
  console.log("PASS creation shortcuts and new knowledge article");
  page = admin;
  await nav("Audit & admin", "Administration");
  await txt("Data retention and backups").click();
  await button("Preview retention");
  await txt("attachments").waitFor();
  await txt("Accounts").click();
  const account = page.locator("details").filter({ has: page.locator(":scope > summary", { hasText: /^sam$/ }) });
  await account.locator("summary").click();
  const profile = JSON.parse(await account.locator("[name=profile]").inputValue());
  profile.roles.push("approve");
  await fill({ profile: JSON.stringify(profile), reason: "Approval coverage" }, account);
  const updated = page.waitForResponse((r) => r.url().endsWith("/admin/account"));
  await account.locator("button.primary").click();
  assert.equal((await updated).status(), 200);
  page = sam;
  assert.equal((await call("records/" + inc)).status, 401);
  await signIn("Sam");
  await nav("My work", "Decisions & tasks");
  await txt("Delegate my decisions").waitFor();
  assert.equal((await call("records/" + inc)).status, 403);
  assert.deepEqual(errors, []);
  console.log("PASS M4 browser reports, administration and retention");
} catch (e) {
  console.error(
    await page
      .locator("body")
      .innerText()
      .catch(() => ""),
  );
  throw e;
} finally {
  await browser.close();
}
