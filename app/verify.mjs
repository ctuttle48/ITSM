// Run with node app/verify.mjs from the project root. Only uses newly generated database names.
import { spawn, execFileSync } from "node:child_process";
import { randomUUID } from "node:crypto";
import { mkdirSync } from "node:fs";
import { delimiter } from "node:path";
import { setTimeout as wait } from "node:timers/promises";
import { once } from "node:events";
import { createServer } from "node:net";
import assert from "node:assert/strict";
const env = process.env;
assert.equal(env.PGHOST, "127.0.0.1");
assert(env.PGPASSWORD && env.PGPORT && env.PGUSER);
const suffix = randomUUID().replaceAll("-", "").slice(0, 12);
const db = "acceptance_" + suffix,
  restored = "recovered_" + suffix;
const local = createServer().listen(0, "127.0.0.1");
await once(local, "listening");
const port = local.address().port;
await new Promise((done) => local.close(done));
Object.assign(env, {
  ITSM_DB: "jdbc:postgresql://127.0.0.1:" + env.PGPORT + "/" + db,
  ITSM_DEMO: "true",
  ITSM_PORT: String(port),
  ITSM_HOST: "127.0.0.1",
  DESK_TEST_URL: "http://127.0.0.1:" + port + "/",
});
function run(name, ...args) {
  return execFileSync(name, args, { windowsHide: true, encoding: "utf8" }).trim();
}
mkdirSync(".local", { recursive: true });
const archive = ".local/" + db + ".dump";
run("createdb", db);
const server = spawn(
  "java",
  ["-cp", "app/target/classes" + delimiter + "app/target/dependency/*", "desk.Server", "web"],
  { stdio: "inherit", windowsHide: true },
);
try {
  for (let i = 0; i < 50; i++) {
    await wait(250);
    assert.equal(server.exitCode, null);
    if (
      await fetch(env.DESK_TEST_URL + "api/v1/info")
        .then((r) => r.ok)
        .catch(() => false)
    )
      break;
  }
  await import("./browser.mjs");
} finally {
  if (server.exitCode === null) {
    let exit = once(server, "exit");
    server.kill();
    await exit;
  }
}
const timestamp = run("psql", "-X", "-At", "-d", db, "-c", "select current_timestamp at time zone 'UTC'");
run(
  "pg_dump",
  "-Fc",
  "--no-owner",
  "--exclude-table-data=sessions",
  "--exclude-table-data=oidc_states",
  "-d",
  db,
  "-f",
  archive,
);
const start = Date.now();
run("createdb", restored);
run("pg_restore", "--exit-on-error", "--no-owner", "-d", restored, archive);
const check = (name) =>
  run("psql", "-X", "-v", "ON_ERROR_STOP=1", "-At", "-d", name, "-f", "ops/reconcile.sql");
const expected = check(db);
assert(expected);
assert.equal(check(restored), expected);
console.log(expected);
console.log(
  "PASS isolated restore",
  db,
  "->",
  restored,
  "in",
  Date.now() - start,
  "ms. Recovery point",
  timestamp,
  "UTC",
);
