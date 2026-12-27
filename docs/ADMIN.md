# Operator guide

Use fictional data only. One organization is assumed. Staff queue membership, module rights, permissions and explicit approval seats are separate checks. Most changes need a reason. Conflict responses require reloading the record.

## Roles

| Training identity | Permissions and scope |
| --- | --- |
| Alex, Sam | Report issues, follow own or shared records, search authorized articles, reply, confirm and rate. Alex is in Operations. Sam cannot order the Operations laptop. |
| Jordan (`tech`) | Desk, IT and Infrastructure queues. Claim, respond, privately annotate, link work, fulfill IT tasks, maintain assets and knowledge. |
| Morgan (`lead`) | Operational queues, incident leadership, change exceptions, reporting, data migration, audit and authorized on-behalf intake. |
| Casey (`manager`) | Decide assigned approval seats. A vote does not grant access to the underlying ticket or its files. |
| Taylor (`facilities`) | The Facilities queue and its tasks, with only the fields authorized for that team. |
| Change reviewer | Operational review and independent validation. The implementer cannot approve or validate their own work. |
| Riley (`admin`) | Accounts, configuration, workflow publication, integration health and audit. No operational queues or automatic approval rights. |

Profiles use arrays of `roles`, `groups` and `modules`, plus `department`, `location` and `manager`. Supported roles include requester, agent, approve, reviewer, publisher, custodian, reports, emergency, exception, data, onBehalf, admin, audit and retention. Team metrics require reports and scoped operational access. Remove obsolete privileges before reassignment. Account changes invalidate sessions. Demonstration picker labels map to synthetic account IDs.

## Navigation

Choose a function in the header, or tap **Menu** on a smaller screen. A chevron indicates more options. Select the bank logo to return home. From a group button, press the up or down arrow to enter the list and Escape to close it. The current section stays highlighted when you open a record.

| Group | Destinations |
| --- | --- |
| My work | Home, My tickets, Workspace, Create work, Decisions & tasks, Inbox and Process flows |
| Incidents | All incidents, My incidents, Report an issue and Incident process |
| Requests | All requests, My requests, Request a service and Request process |
| Changes | Change control, Change calendar, New change, Change updates and Change process |
| Problems | All problems and New problem |
| Knowledge | Knowledge base and New article |
| Assets | Asset inventory, Configuration items and their creation forms |
| Reporting | Executive dashboard, Performance reports, Custom reports and Customer summary |
| Audit & admin | Audit trail, Administration, Workflow builder and Data management |

The menu reflects your permissions and enabled modules. A single destination opens directly. Requesters without the staff calendar can find shared updates in **My work → Change updates**. Staff can still view existing queues when intake is disabled.

## Walkthrough

1. As Alex, report a Network outage. Copy its incident ID. As Jordan, find it in **My work → Workspace**, claim it, start work, post a public reply and resolve with a public explanation. As Alex, confirm and rate it. Under **Reporting → Performance reports**, click the status bar or clock count to list contributing IDs and export those records.
2. As Riley, open **Audit & admin → Workflow builder** and load onboarding. Edit a field or step, run the branch preview, then publish with a reason. Publishing an old definition again creates a new version. Changing the item key creates a clone. Each submitted request retains its original plan. Use Alex to order onboarding. Casey approves the manager seat. Jordan completes the account task and Taylor completes the badge task in **My work → Decisions & tasks**. For laptop orders, Jordan must first assign the device to Alex. Finish fulfillment and have Alex confirm.
3. As Jordan, create a server asset, application and service under **Assets**. Link the incident to the asset with **affects**, then link the asset to the application with **runs on** and the application to the business service with **supports**. Inspect dependencies from either side. Link a problem and create its change. Submit for review, inspect conflicts in **Changes → Change calendar** and obtain an independent decision. Verify the successful closed change on the problem. Draft a reviewed article from a resolution after removing sensitive details.
4. **Reporting → Performance reports** shows operational metrics. **Executive dashboard** allows selecting a month or trailing three-month window. Custom reports can be saved, shared by team and queued. To align a three-month window with a calendar quarter, choose March, June, September or December. Scheduled deliveries use the previous complete calendar period. Recipients sign in for an expiring download. Enable customer aggregates explicitly in reporting settings only after scope review.

## Change control and progress

- In **Change control**, Jordan can select open work, pending approvals, scheduled changes, conflicts or all changes. Filter by service, type, risk and status, or search by ID, title, asset or owner. Select a record to see the change plan and act on the current stage. **Decide** appears for eligible reviewers with an outstanding vote. Morgan can review evidence, choose the approval seat, approve, return or reject, then record a reason.
- **Changes → Change calendar** includes proposals as well as scheduled work. Use the status filter to see just scheduled changes. Select a day to see its agenda in the organization time zone. Use **Show full month** to restore the full agenda. Maintenance windows, freezes and blackouts appear alongside the changes. A window ending exactly at midnight finishes on the preceding date.
- Open an incident, request or change to see its current stage, next action and **Stage history**. **Process flows** explains the main path and alternatives. The history records repeated stages and dates when work returns for more information or a new decision.
- To give a requester a change update, open the change as an agent with access to both records. Expand **Requester updates**, enter the incident or request ID and a reason, and select **Share progress**. The requester and people explicitly included on that ticket can see the change ID, stages, dates and the planned window once scheduled. The update appears on the ticket and in **My tickets → Change updates**. A normal relationship alone grants no change access. The shared view excludes plans, private notes, other tickets, reviewer details and change titles. Use **Stop sharing** to remove the update. Both actions are audited.
- The prepared local training database has an example for Jordan. Open **My tickets → Change updates** to follow the document-processing change. On a fresh installation, create a share using the steps above. Alex can open a personal incident or request to see the requester view.
- Open **Reporting → Executive dashboard** as Jordan or Morgan. The dashboard starts with **All incidents** for the selected period. Pick an impact, an affected CI or asset, an assigned team, or any combination. Search the CI field by name, ID or asset tag, then click a match or choose it with the arrow keys and Enter. The count shows how many incidents match out of the full total. **View records** lists all matches. A stage button narrows the list to that stage. **Export CSV** includes every page of that list.
- **Requests** offers priority and assigned team. **Changes** offers risk, affected CI or asset, and assigned team. Switching tabs clears the filters. **Clear filters** restores the original scope and keeps the selected dates. In **Reporting → Performance reports**, select an activity series and choose **Line** or **Bars**. Open a data point with the mouse, Enter or Space for the source records. See [reporting definitions](METRICS.md) for inclusion rules.

## Workflow maps

```mermaid
flowchart LR
  N[New] --> A[Assigned] --> I[In progress] --> R[Resolved] --> C[Closed]
  I --> H[On hold] --> I
  R -->|Reopen| I
  R -->|Confirmation timer| C
  C -->|Linked follow-up| N
```

```mermaid
flowchart LR
  D[Draft] --> S[Submitted] --> V{Approval?}
  V -->|Required| P[Pending decisions]
  V -->|Skip| F[In fulfillment]
  P -->|Quorum| F
  P -->|Reject| X[Rejected]
  P -->|Return| Q[Clarification] --> S
  F --> T[Required team tasks] --> U[Fulfilled] --> Z[Closed]
  U -->|Issue| F
```

```mermaid
flowchart TD
  C1[Change draft] --> C2[Assessment] --> C3[Approval] --> C4[Scheduled] --> C5[Implementing] --> C6[Validation] --> C7[Review] --> C8[Closed]
  C5 --> Failed --> Rollback --> C7
  C6 --> Failed
  P1[New problem] --> Triage --> Investigation --> Plan[Fix planned] --> Verification --> Resolved --> Closed
  C8 --> Verification
  K1[Article draft] --> K2[Review] --> Published --> Due[Review due] --> K2
  Published --> Retired
  Ordered --> Received --> Stock[In stock] --> Assigned --> Returned --> Stock
  Returned --> Repair --> Stock
  Returned --> Retirement --> Disposed
```

## Configuration

- Admin settings are versioned. Use **Module controls** to inspect active dependencies before changing switches. Disabling intake preserves open records. The change agenda uses the windows in **change**. Window entries need a name, start and end with UTC offset, and optionally a service. Configure voter IDs, percent threshold and template limits here.
- **organization** holds service names, group leads, timezone, file limits, confirmation delay and reopening window. **routing** matches ordered service, location and category rules before the default group. **priority** maps impact and urgency. **sla** contains ordered targets in minutes, thresholds and calendars. Calendar days use ISO Monday 1 through Sunday 7, local times and ISO holiday dates. The final rule must be a fallback. Inspect versions in Audit.
- Catalog fields can use text, dates, numbers, choices, checkboxes, active user and asset choices, and attachments. Conditions use an earlier field key and exact matching value. In the advanced editor, field `read` and `edit` lists restrict groups. Approval stages accept `manager`, `group` or `voters`, optional `required` individuals and `count` or `percent`. A count of 1 means any vote, 100 percent means all. One rejection stops the stage. Task flags include `sequential`, `asset`, `evidence` and `mandatory`. Never put credentials in definitions or settings.
- An approval stage can override `timeoutHours` and `reminderHours`. A timeout alerts the fallback owner and leaves the vote pending. Set `reject` to `impossible` to keep voting after a rejection while a quorum is still achievable. A required voter's rejection still ends the vote.
- Migrating a running request requires both administrative rights and staff access to that request. Provide the displayed record version, current published revision and a reason. This revalidates answers, preserves the clocks, cancels unattempted tasks and restarts approvals. Attempted tasks, protected files and losing answers prevent migration.
- Notifications support placeholders `{id}` and `{state}` only. Use the preview first. Empty templates turn off that event. Review heartbeat, attempts and the failed-job retry action. A failed message may require external reconciliation if the relay accepted it before a process failure.
- **Data** accepts a CSV dry run for authorized staff. Map field keys to source headers, fix row errors, inspect counts and apply the reviewed input. Use unique external IDs and ensure related IDs exist. Imports share intake rules and suppress migration notifications. This is not an automatic transfer of existing browser tickets.
- To place a hold, a data operator who can access the ticket opens **Data management → Legal hold**. Check the record ID, select Keep data and state a reason. A hold protects its attachments, its survey and snapshots containing the ticket.
- For retention, the `admin` and `retention` permissions are both required to approve a policy and apply it. Keep `policyApproved` false during setup. After authorization and a verified backup, preview **Data retention and backups**. Only attachments, expired surveys and report snapshots can be removed. Check each cutoff in `retention.days`, select one class, confirm the count after holds and record the reason. A changed policy revision or count requires a new preview. Changes are permanent. Review the audit event for the outcome.
- Use [the API definition](openapi.json) for versioned routes. Local login returns a bearer session. POST transitions require the latest version and new records require an Idempotency-Key. Provider events require separate environment secrets of at least 24 characters. A verified sender assertion must come from the trusted mail provider. Thread by replyTo event ID. Monitoring correlates by source. Configure source keys to service and CI IDs under connectors.mapping.
- Microsoft sign-in uses the tenant-specific authorization-code flow with PKCE, nonce and state checks, and signed ID tokens. Set ITSM_TENANT, ITSM_CLIENT, ITSM_CLIENT_SECRET and ITSM_BASE. Register the base URL with a trailing slash. Map provider group IDs to scoped roles, groups and modules under connectors.groupMapping. A mapping never grants admin. Discovery is checked before activation. Test with permitted, denied and changed accounts before rollout. See [Microsoft OpenID Connect](https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oidc) and the [authorization code flow](https://learn.microsoft.com/en-us/entra/identity-platform/v2-protocols-oauth-code).
- For a local account, set a per-account environment secret named ITSM_MFA_ followed by the uppercase account ID, containing the base64-encoded TOTP key. Provision the same key in a trusted authenticator out of band. Compose includes ITSM_MFA_ADMIN. The app has no self-service MFA enrollment or recovery yet.
