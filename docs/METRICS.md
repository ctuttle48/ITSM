# Reporting definitions

The dashboard applies the signed-in operator's module and group scope before aggregation. Date inputs are UTC boundaries. From is inclusive and To is exclusive. Monthly labels and executive periods use the organization zone. Customer summaries require an explicit switch, return grouped counts only, and include the caller's own incidents and requests by default. Adding an account ID to reporting.departmentGrants permits its department summary.

| View | Population and formula |
| --- | --- |
| Opened / current status | Work created within the period. Count records per current status, including cancellations. |
| Monthly completed | Incident resolution or request fulfillment clock stop in month. Excludes rejected and canceled records. Reopening clears the current stop. A closed change counts in the month of its actual end, including a completed rollback. |
| Period-end backlog | Records created before the end boundary whose most recent audited state before the boundary was neither closed, resolved, fulfilled, canceled nor rejected. Applies to incidents, requests and problems. |
| First response | Eligible seconds from submission to first human IT public response. A private note, automatic receipt and requester reply do not stop this clock. |
| Resolution and fulfillment | Eligible seconds from submission to resolution or fulfillment. An explicit requester-information hold pauses this clock. Approvals and transfers count. A resolved interval before reopening is excluded. |
| SLA attainment | Separate calculations for each clock. Numerator is completed clocks in the period with elapsed seconds at or below target. Denominator is completed clocks in the period. Both omit canceled and rejected work. Open overdue work is separate. No completed clocks means No data. Drill-down CSV includes seconds, targets and stop times. |
| Open breaches | Current unfinished clocks at or past target on active tickets. These are operational counts independent of completion dates. The risk view starts at 75 percent. |
| Satisfaction | Valid 4 or 5 ratings divided by all valid responses. The date filter uses invitation time. Unanswered invitations do not enter the rating denominator. |
| Response rate | Responses divided by delivered in-app invitations in the invitation cohort. Group by service, team and module. A missing denominator has no percentage. |
| Operational flags | Distinct records matching each flag. Includes major and reopened incidents, failed changes with rollback evidence, emergency changes, overdue tasks, known errors, overdue actions, reviews due, stock and overdue returns. Warranty windows are cumulative 30, 60 and 90 days from the current day. |
| Timing and outcomes | Records created during the selected dates. Mean and median use non-null values. Open age uses current wall time. Time to root cause uses the first fix-plan event. Approval wait sums finished approval stages. Linked incident counts use permitted edges. Knowledge views and helpful votes are cumulative per article. License use is allocations divided by purchased seats per asset. |

### Activity charts

**Monthly activity** shows opened records across modules. Choose Incident, Request or Change to compare opened and completed work by month. The series use independent event dates, so a completion may refer to an earlier opening. The horizontal bars show the current status of records created in the selected range. Select a point or bar for the source records. The monthly data table provides the same measures without a chart.

## Executive view

| Workflow | Optional filters |
| --- | --- |
| Incidents | Impact, affected CI or asset, assigned team |
| Requests | Priority, assigned team |
| Changes | Risk, affected CI or asset, assigned team |

All selected filters must match the same record. The assigned team is the current support group. An affected item is a configuration item or asset directly linked by **affects**. Both records must be in the viewer's reporting scope. Multiple links never multiply the count. Unlinked tickets remain included when the item filter is empty. The team and item menus include choices from all visible history so a KPI can include work opened before the selected period.

The tabs show the unfiltered period totals. The count above the stages shows the selected subset. Filters restrict stages, drill-downs, CSV, trend points and current and comparison KPIs to the selected workflow. Without optional filters, the KPI table covers all authorized modules. A stage counts openings while a KPI may count completions, so their totals can differ.

**Workflow status** counts the current stage of each incident, request and change created in the selected month or the three months ending with that month. Later updates can move a record between stages. Select a populated stage for the records and a CSV export. **Performance trend** displays one KPI for the last 3, 6 or 12 months through the selected month. A gap means there were no eligible observations. Switching between line and bar charts preserves the measure and the time span.

Each month links to the source IDs and their numeric contributions. For percentages, one is a success and zero a miss. The period percentage averages the underlying contributions, so selecting three months does not give a small month disproportionate weight. Median time uses the middle duration or the average of the two middle durations. Prior change is current minus prior, in minutes or percentage points. Higher is better for percentages, lower for elapsed time. Threshold comparison is inclusive. With no observations, the status is **No data**.

| KPI | Observation month | Contribution |
| --- | --- | --- |
| Incident response and resolution, request fulfillment | Corresponding completion | Elapsed eligible time at or below target |
| Incident time to restore | Restoration | Wall minutes between reported start and restoration |
| Change success | Actual end, closed changes | Independent validation passed |
| Problem resolution | Opening cohort | Currently resolved or closed |
| Knowledge helpfulness | Vote submission | Positive vote |
| Device assignment | Acquisition record creation cohort | Currently assigned |

Defaults are editable in reporting.kpis. Age, inventory and cohort state can change on a later run. A scheduled snapshot retains its original authorized projection. A completed quarter is selected by its ending month. Previous-complete-period scheduled reports use the schedule zone and count records created between local calendar boundaries.

## Custom reports

The preview, detail export and summary export use the same requester department, priority, team, service, module and access filters. A scheduled preview covers the previous complete calendar month or quarter in the selected zone. Membership uses the creation timestamp. Detail exports contain approved fields. Summary exports use the selected grouping and measure. Snapshot download checks the recipient against the source rows including when only a summary is exported.

| Measure | Definition |
| --- | --- |
| Records | All matching records, grouped by module, state, team, service, priority or creation month. |
| Distinct owners | Number of different current non-null owner IDs per group. |
| Mean completion minutes | Arithmetic mean of elapsed eligible completion seconds divided by 60 for stopped clocks on records neither canceled nor rejected, rounded to one decimal. No eligible clocks yields No data. |

**Line by month** groups by creation month in the organization time zone. Months between observations show zero for counts and a gap for undefined means. **Bars** uses the selected grouping. The chart, summary table and summary CSV use the same grouped values.

## Limits

Resolution attainment uses the latest active clock on a reopened record. The current dashboard cannot reproduce all historical clock revisions. Department and group scope use current membership and ownership. The linked-record metric requires both records in the selected reporting scope. Case search with zero results is logged for knowledge queries but has no report yet. Scheduled CSV supports detail or grouped summary. Grant changes can block downloads of old snapshots.
