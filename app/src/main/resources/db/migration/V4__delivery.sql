insert into settings(name,value) values
('reporting','{"customers":false,"departmentGrants":[],"linkHours":72,"kpis":[
{"kind":"INC","metric":"finish","label":"Resolution SLA %","direction":"high","minimum":85,"target":95},
{"kind":"INC","metric":"first","label":"Response SLA %","direction":"high","minimum":85,"target":95},
{"kind":"INC","metric":"restore","label":"Median restore (min)","direction":"low","minimum":240,"target":120},
{"kind":"REQ","metric":"finish","label":"Fulfillment SLA %","direction":"high","minimum":85,"target":95},
{"kind":"CHG","metric":"success","label":"Change success %","direction":"high","minimum":90,"target":98},
{"kind":"PRB","metric":"resolved","label":"Problems resolved %","direction":"high","minimum":70,"target":90},
{"kind":"KB","metric":"helpful","label":"Helpful votes %","direction":"high","minimum":70,"target":85},
{"kind":"AST","metric":"assigned","label":"Assigned devices %","direction":"high","minimum":60,"target":80}]}'),
('connectors','{"rest":true,"monitoring":false,"inbound":false,"entra":false,"serviceUser":"tech","mapping":{},"groupMapping":{}}'),
('retention','{"policyApproved":false,"days":{"tickets":2555,"attachments":365,"surveys":730,"reports":365,"integrations":180,"audit":2555}}');
alter table work add column legal_hold boolean not null default false;
create table report_defs(
 id uuid primary key, creator text references people not null, name text not null, definition jsonb not null, created timestamptz not null, paused boolean not null default false
);
create table snapshots(
 id uuid primary key, report uuid not null references report_defs, recipient text not null references people,
 period_start timestamptz not null,period_end timestamptz not null,created timestamptz not null,expires timestamptz not null,
 snapshot jsonb not null,unique(report,recipient,period_start)
);
create table connectors(
 channel text not null,event text not null,actor text not null,at timestamptz not null,
 outcome text not null,attempts int not null default 1, record text references work,primary key(channel,event)
);
create table oidc_states(state text primary key,nonce text not null,verifier text not null,expires timestamptz not null);
create table import_log(batch uuid primary key, actor text references people, created timestamptz, result jsonb not null);
create table backup_log(id uuid primary key, at timestamptz not null, outcome text not null, duration_ms bigint not null);
alter table ratings add column at timestamptz default now();
alter table people add column otp_step bigint;
create index on jobs(kind,state);
create index on connectors(at);
