// Windows training launcher for the prepared portable workspace. Fresh installations use Compose.
import { readFileSync, writeFileSync, mkdirSync, openSync, closeSync, realpathSync } from "node:fs";
import { resolve, delimiter } from "node:path";
import { spawn, spawnSync } from "node:child_process";
import { setTimeout as wait } from "node:timers/promises";
import { createConnection } from "node:net";
import assert from "node:assert/strict";

const tools = resolve("../.tools");
const pg = resolve(tools, "pgsql/bin");
const java = resolve(tools, "jdk21.0.13_1/bin/java.exe");
const cluster = resolve(tools, "itsm-pg");
const base = "http://127.0.0.1:8090/";
const cp = "app/target/classes" + delimiter + "app/target/dependency/*";
const read = (path) => readFileSync(path, "utf8").trim();
const env = {
  ...process.env,
  ITSM_HOST: "127.0.0.1",
  ITSM_PORT: "8090",
  ITSM_BASE: base.slice(0, -1),
  ITSM_DEMO: "true",
  ITSM_SMTP: "127.0.0.1:1028",
  PGUSER: "itsm",
  PGDATABASE: "desk",
  PGPORT: "55438",
  PGHOST: "127.0.0.1",
  PGPASSWORD: read(resolve(tools, "db-local.pw")),
  ITSM_DB: "jdbc:postgresql://127.0.0.1:55438/desk",
};
mkdirSync(".local", { recursive: true });
function start(name, command, args) {
  const log = openSync(".local/" + name + ".log", "a");
  const child = spawn(command, args, { env, detached: true, windowsHide: true, stdio: ["ignore", log, log] });
  closeSync(log);
  writeFileSync(".local/" + name + ".pid", String(child.pid));
  child.unref();
}
function alive(name) {
  try {
    const id = Number(read(".local/" + name + ".pid"));
    if (!Number.isInteger(id) || id <= 0) return false;
    process.kill(id, 0);
    return true;
  } catch {
    return false;
  }
}
function listening(port) {
  return new Promise((ok) => {
    const socket = createConnection({ host: "127.0.0.1", port });
    socket.on("connect", () => {
      if (port === 1028) {
        let greeted = false;
        socket.setTimeout(2500, () => socket.destroy());
        socket.on("data", (data) => {
          if (!greeted) {
            greeted = true;
            socket.write("QUIT\r\n");
          } else socket.end();
        });
        socket.on("close", () => ok(greeted));
      } else {
        socket.end();
        ok(true);
      }
    });
    socket.on("error", () => ok(false));
  });
}
async function ready(fn) {
  for (let i = 0; i < 60; i++) {
    if (await fn()) return;
    await wait(300);
  }
  throw Error("Startup timed out. Check the .local logs.");
}
if (!(await listening(55438))) {
  start("postgres", resolve(pg, "pg_ctl.exe"), [
    "start",
    "-D",
    cluster,
    "-l",
    resolve(tools, "pg-local.log"),
    "-o",
    "-p 55438 -h 127.0.0.1",
    "-w",
  ]);
  await ready(() => listening(55438));
}
const sql = spawnSync(resolve(pg, "psql.exe"), ["-X", "-Atc", "show data_directory"], {
  env,
  windowsHide: true,
  encoding: "utf8",
});
assert.equal(sql.status, 0, "Unable to reach the training database");
assert.equal(realpathSync(sql.stdout.trim()), realpathSync(cluster), "Unexpected training database");
if (!(await listening(8090))) {
  start("web", java, ["-cp", cp, "desk.Server", "web"]);
  await ready(() => listening(8090));
}
const info = await (await fetch(base + "api/v1/info")).json();
assert.equal(info.demo, true, "Port 8090 does not belong to the training service");
if (!(await listening(1028))) {
  start("mail", java, [
    "-cp",
    "app/target/test-classes" + delimiter + read("app/target/testpath"),
    "desk.MailSink",
  ]);
  await ready(() => listening(1028));
}
for (const mode of ["scheduler", "worker"])
  if (!alive(mode)) start(mode, java, ["-cp", cp, "desk.Server", mode]);
console.log("Local IT Service Center is ready at " + base);
