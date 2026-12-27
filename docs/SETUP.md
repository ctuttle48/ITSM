# Setup and recovery

## Prepared Windows machine

Double-click **start-desk.cmd** in the Git checkout. It opens [the local portal](http://127.0.0.1:8090/). The separate **start.cmd** runs only the original public demo. Both can coexist. The new launcher uses the prepared sibling `../.tools/` folder, the already built `app/target/`, local PostgreSQL on loopback port 55438, a local mail sink on 1028 and training data in database `desk`. It can reopen a running server. Rebuild and restart processes after changing Java code. Refresh for CSS changes and rebuild the JS bundle after JSX edits.

The Java server serves only the browser bundle and the approved static assets from the Git root. Flyway applies versioned migrations from `app/src/main/resources/db/migration`. PostgreSQL owns the shared records and files. The old `.itsm-demo` files and browser storage are untouched. No automatic import takes place. The portable binaries, database, passwords, local logs, test archives and build outputs are excluded from Git.

## New machine with Docker Compose

Use a new development environment. Copy `.env.example` to `.env` in the Git root. Set two different high-entropy passwords in `PGPASSWORD` and `DB_BOOTSTRAP_PASSWORD` using your secret manager. Use `ITSM_DEMO=true` only on a trusted local training machine. The role buttons give anyone who can reach the application access to synthetic accounts, including an administrator.

```sh
docker compose config --quiet
docker compose up -d --build
docker compose ps
docker compose logs migrate web scheduler worker
```

The one-time migration service should exit successfully. The web server binds to host loopback port 8090. Mailpit captures mail at [port 8025](http://127.0.0.1:8025/). The backup container writes custom PostgreSQL archives to volume `archive`. To stop while keeping data, use `docker compose down`. Avoid the volume removal flag. Do not reuse a training volume for real accounts.

For a separate non-demo install, use a new database, `ITSM_DEMO=false`, an initial `ITSM_ADMIN_PASSWORD` of at least 16 characters and a distinct project/volume. The bootstrap login is `admin`. Remove the bootstrap password from the environment after initial provisioning. Provision staff and approvers and replace sample owner IDs before accepting work. The Compose configuration was validated here. Image builds, service startup and automated backup rotation under Docker still need a host with Docker Engine.

## Direct build and verification

Use JDK 21, Maven 3.9.11, Node 22, PostgreSQL 16 clients and server, and Chrome. Start in the Git root. Set `JAVA_HOME`, `PGHOST=127.0.0.1`, `PGPORT`, `PGUSER`, `PGPASSWORD` and `ITSM_DB=jdbc:postgresql://127.0.0.1:5432/desk` with the same host and port. Use a disposable database user with schema privileges for tests. The recovery harness also needs permission to create databases. Keep those privileges away from the runtime database user. Do not point the test suite at live data.

```sh
cd app
npm ci --ignore-scripts
npm run build
cd ..
mvn -B -f app/pom.xml package
node app/verify.mjs
java tests/PreviewTest.java
```

JUnit creates randomly named test schemas and removes those schemas on completion. The verification script creates two uniquely named synthetic databases, runs Chrome against an ephemeral Java server, creates a local dump under `.local/`, restores into the second database, and compares fingerprints. It keeps these databases for inspection. Note the names printed at the end and remove only that run's disposable databases when finished. Set `CHROME_PATH` if Chrome is outside normal installation locations.

For manual use set `ITSM_DEMO=true` and `ITSM_SMTP=127.0.0.1:1025` with a local mail sink. Run each process from the repo root in a separate terminal.

```sh
java -cp 'app/target/classes:app/target/dependency/*' desk.Server web
java -cp 'app/target/classes:app/target/dependency/*' desk.Server scheduler
java -cp 'app/target/classes:app/target/dependency/*' desk.Server worker
```

On Windows use a semicolon in the classpath. The prepared Windows launcher uses the GreenMail test classpath file produced by `mvn -f app/pom.xml dependency:build-classpath -Dmdep.outputFile=target/testpath`. The self-hosted server defaults to port 8090. Set `ITSM_BASE` to the matching origin without a trailing slash. The scheduler scans every 30 seconds. Jobs are stored in PostgreSQL, claimed with row locks and retried with backoff. Verify both heartbeats in Admin. A successful SMTP handoff does not prove inbox delivery.

## Optional three-month training history

The prepared Windows portal already has this batch. For another local V6 demo with the original 14 training accounts, HQ and Branch, and unmodified catalog items, first take a backup. Use the direct build instructions and a loopback PostgreSQL database named `desk`. With `ITSM_DEMO=true` and the original demo initialized, run these commands from the Git root on Windows.

```powershell
mvn -f app/pom.xml test-compile
java -cp "app/target/test-classes;app/target/classes;app/target/dependency/*" desk.TrainingHistory --through 2026-12-26
```

Use a colon between classpath entries on Linux. The date is the final training day in America/Chicago. Choose a date on or after the 20th of its month with 4:30 p.m. already in the past. The batch starts on the first day two months earlier. It adds 486 fictional employees with no passwords and 33 locations, bringing the roster to 500 people at 35 locations. It creates 630 incidents, 175 requests, 84 changes, 35 problems and 630 assets. Existing tickets are additional. Sign in as Jordan and open **Reporting → Performance reports**, **Reporting → Executive dashboard** or **Changes → Change calendar**. The help article metrics are independent of this batch.

The test-only loader uses application transitions and import mode. It suppresses historical deliveries, validates the totals and commits in a single database transaction. The import log prevents a second load even with a different date. New work has external IDs starting with `training-history-v1/`. Open items are subject to the regular scheduler after import. Use a disposable database to practice a different set of dates. Never run the fixture on production records.

## Recovery runbook

1. Restrict operators, storage and database credentials. Quiesce intake and job processing for a comparable reconciliation point. Record UTC time, migration level and the source connection name. Use the latest verified archive available before an incident. The Compose backup interval defaults to 86400 seconds and local retention to 14 days. Set `BACKUP_INTERVAL` and `BACKUP_DAYS` after agreeing on acceptable data loss. Review `backup_log`, backup container logs and off-host copy status.
2. Run the following with PostgreSQL client environment variables pointing at an isolated host. Generate the source archive and counts on the source host first. Use a unique, empty target and keep all outbound connections off during recovery. The archive includes uploaded file bytes and history. Local sessions and one-time OIDC challenges are excluded.

```sh
pg_dump -Fc --no-owner --exclude-table-data=sessions --exclude-table-data=oidc_states -d desk -f desk.dump
psql -X -v ON_ERROR_STOP=1 -At -d desk -f ops/reconcile.sql > expected.txt
createdb isolated_recovery
pg_restore --exit-on-error --no-owner -d isolated_recovery desk.dump
psql -X -v ON_ERROR_STOP=1 -At -d isolated_recovery -f ops/reconcile.sql > restored.txt
diff expected.txt restored.txt
```

3. Match counts and content fingerprints for work, file bytes, replies, relationships, change update permissions, history, configuration, tasks and catalog versions. Open sampled records as authorized users. Inspect queued deliveries and invalidate stale identity sessions before any cutover. Reconcile intervening events, get operator approval, then switch the application connection. Keep the former database for rollback.
4. A database dump contains account hashes, protected records and potentially queued messages. Secure and encrypt it with operator-managed storage and keys. Secret environment values and deployment configuration require separate recovery. The local volume alone does not cover host loss. Rehearse encrypted off-host restore and point-in-time recovery before rollout. The measured synthetic run is recorded in [progress](ITSM_PROGRESS.md).

## Release gates

- Confirm audience, organization boundaries, locations, identity system and hosting environment. This schema assumes a single organization. Agree on peak users, tickets per day, file limits, support calendars, SLA commitments, approval authorities and escalation contacts.
- Confirm retention, legal-hold authority, acceptable data loss, recovery time, backup custodians and audit export rules. Inventory source IDs, attachments, assets, knowledge and existing ticket versions before any migration. Use synthetic replicas in development. Dry-run with row mappings and counts, verify external IDs, links, samples and file fingerprints, and agree on rollback and migration cutover before importing live data.
- Disable demo access, isolate database networks, use separate least-privilege migration and runtime roles, require MFA, review group mappings and test last-admin recovery. Configure TLS at the trusted ingress, secure database transport and storage encryption, review request limits and session handling, and perform independent application, dependency and container security reviews.
- Verify notifications against approved relay and test recipients first. Configure production monitoring for job lag, failures, invalid sign-ins, backup freshness, storage, audit integrity and service health. Obtain branding approval. Resolve the open items in [progress](ITSM_PROGRESS.md) before real employee use.
