# ITSM implementation log

## Starting point and plan

The original Java and React preview has a local file store and a static GitHub Pages mode. It has no shared database, authentication, scoped workflows or durable jobs. The working tree was clean at ab9d93d. The isolated baseline `java tests/PreviewTest.java` passed on December 26, 2026 with the workspace JDK 21.

Preserve the preview, existing ticket files and public static site. Reuse React, shared styles and Java. Build a separate self-hosted server and PostgreSQL database under the same repository. Use synthetic data only. No publishing without local review and explicit approval.

1. Establish migrations, scoped accounts, audit, jobs and incident intake through confirmation. Test clocks, access boundaries, major incidents and reporting.
2. Add versioned catalog forms, approvals, delegation, tasks and surveys. Check onboarding, eligibility and frozen definitions.
3. Connect Change, Problem, Knowledge and Assets through the CMDB. Check scheduling, separation of duties and traceability.
4. Add consolidated reporting, delivery, integrations and operational tooling. Re-run all checks against a clean database and verify recovery.

## Current state

[Run locally](SETUP.md) · [Operator walkthrough and role matrix](ADMIN.md) · [Metric definitions](METRICS.md) · [REST contract](openapi.json) · [Dependencies](DEPENDENCIES.md)

This build is for evaluation with fictional data. The four milestones have running workflows and automated checks. Production release remains open. See the acceptance tables, unresolved work and restart point at the end. This work is local to the checkout. The original preview and GitHub Pages frontend are unchanged.

## Build history

### M1 • December 26

Applied V1 to a clean local PostgreSQL 16 database. Built React with esbuild. Six IncidentTest checks passed (outageThroughClosure, holidayFriday, privateAccessAndAudit, thresholdsOnce, majorReview, clockDenominators). Confirmed a real browser submission via Alex on port 8090. Independent SLA denominator test uses a full shift. Append-only audit and private message scope tested. Still to verify file access, email retries and all screens. Next is V2 catalog, delegation, fulfillment and feedback.

### M2

V2 adds item versions, approval seats, tasks and feedback cohorts. All ten current PostgreSQL tests passed, including CatalogTest.laptopEligibility, approvalPrivacyAndQuorum, pinnedOnboarding and feedbackCohort. A requester projection originally omitted the pinned revision. This was corrected before rerunning the suite. Builder and work queues compile. Advanced conditions, authorized workflow migration and broader role tests remain open. Next is shared asset and change traceability.

### M3

V3 applied successfully, 13 tests passing. OperationsTest.traceFixToArticle, conflictsAndBlackout and selfServiceAndCustody test directed traversal with a cycle, assessment and protected review, major process links, conflict blocks, independent validation, article audience, hardware assignment and fulfillment. Two earlier tests were updated to require every result for an unrelated viewer to be a visible article after article seeding. Basic module status and category reports are live. Deeper metric coverage and calendar controls remain. Next is V4 reports, adapters and recovery.

### M4 in progress

20 tests passing including DeliveryTest (12-month scores, previous quarter retry/revocation, imports, email retry against GreenMail and module switching), ConnectorTest (loopback signed identity tokens, alert deduplication, inbound threading) and all earlier tests. V4 and React operational controls built in source. Next run HTTP/browser checks, apply V4 to preview and exercise pg_dump/pg_restore on isolated synthetic databases. Docker is absent locally. No real tenant, SMTP or operational integrations enabled.

### First end-to-end baseline

HTTP integration test brought suite to 21 passing tests. A clean-install Chrome run with four migrations passed M1 submission and confirmation, M2 admin publication and two-team fulfillment, M3 navigable impact and calendar, M4 reports and retention. Verified a full pg_dump and isolated restore at 2026-12-26 23:16:32 UTC in 1,062 ms. Compared counts and aggregate fingerprints for 12 work records, 1 attachment, 2 replies, 3 edges, 29 audit events, 2 tasks, 13 settings and 3 catalog versions. Current focus is deployment, scope hardening, remaining admin controls and handoff.

### V5 verification

Added field-level file access, integration replay, heartbeat and delivery history, module dependency preview, branding, exportable SLA drill-downs and permission/clock tests. 27 Java tests and four Playwright sections pass. Latest verified pg_dump was restored in 747 ms at recovery point 2026-12-26 23:27:51 UTC. Standalone Docker Compose v2.39.4 validated compose.yaml. No Docker daemon is installed. Server, scheduler and worker are running with GreenMail on loopback. A first-run UI test exposed a race between refreshing data and opening a modal. Separated identity refresh and verified the posted reply before opening the next dialog. Remaining work includes final QA, documentation and updating test evidence.

## Verification and handoff • December 26, 2026, Central time

The V5 run applied V1–V5 from an empty PostgreSQL 16.9 database. The React bundle built and the Java 21 package compiled. All **31 JUnit tests** passed with zero failures, errors or skips across seven classes. All four Chrome sections passed without uncaught page exceptions. The separate legacy preview test passed including a restart. The test-only SLF4J dependency reported that no binding was installed and selected its no-op logger. The requester home was also checked at desktop and 390-pixel widths. The local training site is on loopback port 8090. The original demo still responds on 8080. The scheduler and worker each recorded a heartbeat after restart.

Commands were run from the Git root with portable tools on PATH, an offline Maven cache and the synthetic database environment described in [Setup](SETUP.md).

```sh
esbuild app/ui/main.jsx --bundle --outfile=app/target/desk.js
mvn -o -B -f app/pom.xml package -DskipTests
mvn -o -B -f app/pom.xml test
mvn -o -B -f app/pom.xml package
node app/verify.mjs
java tests/PreviewTest.java
docker-compose config --quiet
node app/local.mjs
```

The V5 recovery point was **2026-12-27 00:22:17.67626 UTC**. The test stopped the scratch web server, dumped `acceptance_cdc3b8a00f75`, created `recovered_cdc3b8a00f75`, restored to it and ran both reconciliation queries. Creating the target, restoring and comparing took **694 ms** on this small dataset, excluding dump time. Counts and aggregate fingerprints matched for 12 records, 1 file including bytes, 2 replies, 3 relationships, 29 audit entries, 13 settings, 3 catalog versions and 2 tasks. Production recovery time and data loss limits remain owner decisions. No company database or real provider was used.

### Milestone demonstrations

| Milestone | Verification | Observed result |
| --- | --- | --- |
| 1 | `app/browser.mjs` M1 and `IncidentTest.outageThroughClosure` | Pass. Alex reported the outage, Jordan replied and resolved, Alex confirmed and rated, and the chart linked to the incident. The controlled test measured 5 minutes to first response and 13 to resolution. |
| 2 | Browser M2, `CatalogTest.pinnedOnboarding` and `explicitMigration` | Pass. Riley published a clone in the UI, Casey approved and IT and Facilities finished separate tasks. The server also verified mandatory gates, explicit migration with preserved clock and rejection without new tasks. |
| 3 | Browser M3 and `OperationsTest.traceFixToArticle` | Pass in combination. Chrome navigated the asset impact chain and opened the calendar. The server test traced the cycle, problem, independently approved and validated change, and published article. The complete fix was exercised through Java. |
| 4 | Browser M4, `DeliveryTest`, `HttpTest` and `app/verify.mjs` | Pass in combination. Browser checked executive measures, CSV download and retention. Server tests checked quarter boundaries, retry, authorization and intake switches. A clean database restore matched the source. |

### Capability coverage

A pass applies to the checks described in the row. The last column identifies additional work and limits on what the checks prove. Tests live in [the Java test directory](../app/src/test/java/desk) and [the browser suite](../app/browser.mjs).

| Capability | Milestone | Automated evidence | Result | Remaining work |
| --- | --- | --- | --- | --- |
| Self-service | 1–3 | `OperationsTest.selfServiceAndCustody`, browser M1–M2 | Pass. Own incident and laptop, published search hit, staff answer hidden. | Keyboard, mobile and screen reader review of every flow. |
| Service catalog | 2 | `CatalogTest.laptopEligibility`, browser M2 | Pass. Shipment requires an address, pickup omits it and ineligible intake is denied. | Test the full input matrix and more complex branch validation. |
| Approvals | 2 | `CatalogTest.approvalPrivacyAndQuorum`, `quorumAfterMinorityRejection` | Pass. Expired delegation denied, one seat per decision, 2 of 5 insufficient, 3 sufficient. Timeouts alert without approval. | Test leave coverage after seat creation and concurrent decisions. |
| Role-based security | 1–4 | `HttpTest.scopedRestAndRestart`, `PolicyTest.restrictedCatalogAttachment`, `CatalogTest.approvalPrivacyAndQuorum`, browser M2 | Pass for tested paths. Manager sees a decision without request details. Admin alone cannot read tickets. | Expand cross-channel tests for every role, import, group change and template. |
| Audit history | 1–4 | `IncidentTest.privateAccessAndAudit`, `CatalogTest.approvalPrivacyAndQuorum`, `explicitMigration` | Pass for transfer values, timestamp and reason, delegated actor/seat, configuration actor, migration revision and blocked deletion. | Assert all before/after fields on every audit action. Separate production database roles. |
| Escalations | 1–2 | `IncidentTest.thresholdsOnce` | Pass. 75, 90 and 100 minutes each trigger once despite repeated ticks and a 60-minute pause. | Exercise process crashes, backlogs and real recipient routing. |
| Major incidents | 1 | `IncidentTest.majorReview` | Pass. Lead, communications, approval, restoration and required review action. | Exercise multiple audience groups and follow-up reminders. |
| Change calendar | 3 | `OperationsTest.conflictsAndBlackout` | Pass. Both blocking IDs shown, unauthorized override denied, authorized exception and resubmission checked. | Test separate window conflicts and simultaneous scheduling. |
| CMDB | 3 | `OperationsTest.traceFixToArticle`, browser M3 | Pass for directed impact, reverse incident traversal and a cycle. | Verify owner display and large graphs with restricted intermediate nodes. |
| Notifications | 1–4 | `DeliveryTest.mailRetry`, `CatalogTest.quorumAfterMinorityRejection` | Pass. Template preview, initial failure, successful local SMTP retry, one redacted email, reminder deduplication and stale work checks. | Reconcile ambiguous relay acceptance and test production relay. |
| Integrations | 4 | `HttpTest.scopedRestAndRestart`, `ConnectorTest.monitoringAndInbound`, `ConnectorTest.localEntra`, `PolicyTest.failedEventReplay` | Pass locally. REST idempotency, provider authentication, alert correlation, threading, replay and signed identity allow/deny/group changes. | Verify live provider consent, mappings, connector health and recovery. |
| Satisfaction | 2 | `CatalogTest.feedbackCohort`, `PolicyTest.delayedInvitationAndClockResume` | Pass for both ticket types, uniqueness, delayed reclosure and unanswered denominator. | Add multi-team cohort, expiration and comment access cases. |
| Data management | 4 | `DeliveryTest.migrationAndHold`, `DeliveryTest.retentionRespectsHolds`, `app/verify.mjs` | Pass for invalid and corrected CI CSV, linking, export sanitization, retention preview, denied execution, held file and snapshot, permitted removal of one synthetic file, rollback after a forced database error, failure audit and isolated recovery. | Rehearse all module mappings and multi-user holds. |
| Executive dashboard | 4 | `DeliveryTest.annualKpis`, browser M4 | Pass. Twelve monthly observations, opposite target directions and visible source IDs reconciled. | Extend fixtures to all six modules and multiple groups. |

### Seven additional scenarios

| Requirement | Milestone and automated test | Result |
| --- | --- | --- |
| Friday P2 and Monday holiday | 1 · `IncidentTest.holidayFriday`, `PolicyTest.overnightAndDaylightSaving` | Pass. May 22 at 16:45 Chicago → May 26 at 08:15 Chicago. A private note did not stop the clock. Both DST weekends tested. |
| Copied ticket and file URLs | 1–4 · browser M1, `HttpTest.scopedRestAndRestart`, `PolicyTest.reportRestrictions` | Pass. Protected browser route, internal and external API, search, file, dashboard, preview and restricted aggregate checks. |
| Published version during fulfillment | 2 · `CatalogTest.pinnedOnboarding`, `explicitMigration` | Pass. Existing work kept v2, new work took v3, unfinished mandatory work prevented fulfillment. Explicit migration separately tested through completion. |
| Implementer separation | 3 · `OperationsTest.traceFixToArticle` | Pass. Attempt to use another approver's seat denied. Independent approval and validation succeeded. Implementer's own validation denied. |
| Nine of ten clocks met | 1–4 · `IncidentTest.clockDenominators` | Pass. 90%, 10 completed, two open breaches and one canceled ticket excluded. CSV has ten rows plus the header. |
| January 1 retry and revocation | 4 · `DeliveryTest.quarterlyRetryAndRevocation`, `DeliveryTest.scopedCustomAggregations` | Pass. Preview excluded a January ticket, mean completion was 15 minutes and an unrelated team saw no rows. October 1 to January 1 exclusive in Chicago, one snapshot and delivery job for duplicate scheduling and generation. Download denied after access removal. |
| Module restart | 4 · `DeliveryTest.moduleSwitch`, `HttpTest.scopedRestAndRestart` | Pass. Disabling blocked intake. After re-enabling and restarting HTTP, file link, deadline, settings history and intake were checked. Separate backup verification compared file bytes. |

### Open issues and production dependencies

- The direct Java installation and database restore ran locally. Compose syntax passed validation. No Docker Engine was available to exercise image builds, service health, backup rotation, failure alerts or volume recovery. Verify those on a clean Docker host. Production also needs external monitoring, protected off-host backups and a recovery rehearsal at representative volume.
- Only loopback test providers and synthetic identities were used. Entra tenant, client registration, secret and group mappings, trusted email events, webhook keys, and an approved SMTP relay are needed for live verification. Outbound mail assumes a trusted relay. TOTP keys require out-of-band provisioning. Enrollment, recovery, connector diagnostics and activation controls need more work.
- Workflow conditions are ordered equality tests. The builder uses advanced JSON for several settings. Linting cannot prove every possible branch has work. Complex nested approvals, arbitrary dependencies, per-action recipient overrides and coverage for absent approvers need follow-up. SLA selectors use exact matches. More regression cases are needed for changes, asset lifecycle exceptions and all module combinations.
- Custom reports support counts, distinct owners and mean completion time with table, bar or monthly line display, plus detail or summary CSV. Scheduled previews use the same prior complete period as scheduled delivery. Review the [metric caveats](METRICS.md), including historical revisions, zero-result searches and cohort state. Check query costs with production-sized data. Delivery uniqueness covers the local queue and normal retries. A relay that accepts mail and then disconnects needs operational reconciliation.
- CSV supports mapped intake and links. Full historical replay, existing portal migration and attachment batch transfer remain open. Retention preview covers six classes. Authorized execution is limited to attachments, surveys and report snapshots with preview, count confirmation and reason. Ticket, integration and audit purging require further policy and implementation work. Verify policy ownership, backup and hold propagation for every record type before enabling removal.
- The UI and authorization checks require independent accessibility, load, security and account recovery testing. File type and size checks do not provide malware scanning. Review bulk permissions, disabled-module dependencies, session limits and database grants. Complete the owner decisions in [Setup](SETUP.md#release-gates) before onboarding staff. Keep training access restricted to loopback.

### Local training dataset • December 26, 2026

The [optional loader](SETUP.md#optional-three-month-training-history) ran on a separate V5 demo database first. A second rehearsal checked all four incident priorities and all three services in each month. Repeating the load created no duplicates. The prepared portal database was backed up before the final import. The original 14 account profiles and 10 records matched the pre-load comparison, excluding changing SLA counters. The January-to-September gap on the executive graph and the empty knowledge votes are intentional in this three-month exercise.

| Added in 2026, Central time | Incidents | Changes | Requests | Problems | Assets | Total |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| October | 200 | 25 | 54 | 12 | 210 | 501 |
| November | 201 | 27 | 55 | 12 | 210 | 505 |
| December through the 26th | 229 | 32 | 66 | 11 | 210 | 548 |
| Added | 630 | 84 | 175 | 35 | 630 | 1,554 |

Verified in PostgreSQL and through Chrome on port 8090. The training roster has 500 people across 35 sites. The new records include 1,008 relationships, 222 approval stages, 218 tasks and 467 responses. Every site appears in each of the five modules. All 500 people hold equipment and no device has two active holders. Historical creation queued no mail. After import, the scheduler resumed reminders for active work using the local training inbox. Jordan's workspace, reports, executive dashboard and calendar, Alex's personal list and Riley's roster passed. The pre-existing two incidents and one request make the portal totals 632 incidents and 176 requests immediately after import. All 31 JUnit cases and the standalone preview check passed again.

### V6 change control and reporting • December 26, 2026

The [walkthrough](ADMIN.md#change-control-and-progress) covers the change register, voting, month and agenda calendar, workflow stages, process diagrams and charts. V6 adds explicit sharing of a change's progress with a ticket. The local training database was backed up before migration. One demonstration share connects a synthetic document-processing change to Jordan's fictional incident. No business ticket was used for the demonstration.

- All 34 JUnit tests passed. The original Java preview passed its persistence check. Chrome completed the four scenarios against a new V1–V6 database. The extended cases exercised approval, scheduling, calendar navigation, restricted requester access, process steps, keyboard access to source records and custom bar and line displays.
- The synthetic recovery point was 2026-12-27 02:10:36.968352 UTC. The isolated restore and comparison took 563 ms, excluding dump time. Counts and fingerprints matched for 13 records, 37 audit entries, 4 relationships, 1 change update, 1 attachment, 2 replies, 3 catalog versions, 13 settings and 2 tasks.
- On port 8090 the served JS and CSS matched the checkout. Chrome checks at 1440 and 390 pixels covered the populated dashboard, control register, calendar, approval plan, shared change and personal ticket views. The 84 training changes included 7 open, 1 awaiting a decision and 4 scheduled. Counts reflect the training data at verification time.

### Executive report filters • December 26, 2026

Added optional [workflow filters](METRICS.md#executive-view) without a schema change. The local Chrome check showed 231 incidents for December, 51 with high impact and 26 of those assigned to Infrastructure. Selecting a specific affected asset narrowed the result to one synthetic incident. Switching to the three-month period with impact and team selected returned 66 of 632 incidents. Clearing the filters restored the original December counts. The desktop and phone checks used 1440 and 390 pixel widths.

All 36 JUnit tests passed, including one incident with two affected items and a viewer without CMDB permissions. The clean Chrome run covered an empty result, combined filters, KPI source membership, the CSV contents and reset. Recovery at 2026-12-27 02:25:03.312417 UTC matched all nine groups in 588 ms on the synthetic fixture. The original preview persistence test passed.

### Grouped navigation • December 26, 2026

The [navigation guide](ADMIN.md#navigation) maps the new groups to each destination. Verified all eight training sign-ins in Chrome from 320 to 1440 pixels wide. The lead sees nine top-level groups, the IT agent eight, the requester four and the administrator three. Smaller screens use a single Menu button. The JavaScript and CSS served on port 8090 matched the build.

The clean browser run exercised mobile group switching, keyboard focus, role visibility, filtered lists and direct form links. It saved a test knowledge draft and ran all four workflow scenarios. The isolated restore matched all nine groups at 2026-12-27 02:34:19.142477 UTC. All 36 JUnit cases and the original Java preview persistence check passed.

### Workflow regression checks • December 27, 2026

Chrome verified delegated approval, transfer of an account setup task to Facilities, and completion of both tasks. Two concurrent schedule submissions from the same change version produced one success, one conflict and one version increment. Granting Sam approval access invalidated the old session. Signing in again exposed the decisions queue while the unrelated incident remained restricted.

All 36 PostgreSQL tests and the original preview test passed. The isolated restore matched all nine reconciliation groups at 2026-12-27 16:43:54.628712 UTC. Both previews served matching assets. Docker Engine was unavailable, so the scheduled backup still needs a separate rehearsal.

### Restart point

Use the Git root containing `start-desk.cmd`. Continue from V6 with an additive migration for schema changes. Start by exercising `docker compose up -d --build` against a disposable training volume on a Docker host and reconcile one scheduled backup. Plan retention for ticket, audit and integration history with the owner before adding destructive behavior. Rerun the commands above. Do not import real records, enable external deliveries or commit this work without the applicable owner approval.
