update settings set value=value||'{"REQ":true}'::jsonb where name='modules';
insert into settings(name,value) values ('survey','{"enabled":true,"delayHours":0,"expiresDays":30,"reminderDays":7,"followUp":"lead"}'),
('approvals','{"fallback":"lead","timeoutHours":48}');
create table catalog(item text not null,revision int not null,status text not null,definition jsonb not null,primary key(item,revision));
create unique index active_workflow on catalog(item) where status='Published';
insert into catalog values
 ('laptop',1,'Published','{"name":"Laptop","service":"Workplace","department":"Operations","team":"IT","hours":40,"fields":[{"name":"delivery","label":"Delivery","type":"dropdown","options":["Pickup","Ship"],"required":true},{"name":"address","label":"Delivery address","type":"text","required":true,"when":"delivery","equals":"Ship","read":["IT"]}],"stages":[{"manager":true}],"tasks":[{"name":"Prepare computer","team":"IT","asset":true,"evidence":true}]}'),
 ('onboarding',1,'Published','{"name":"New employee onboarding","service":"Workplace","team":"IT","hours":40,"fields":[{"name":"start","label":"Start date","type":"date","required":true},{"name":"manager","label":"Manager","type":"user","required":true,"read":["IT"]},{"name":"department","label":"Department","type":"dropdown","required":true,"options":["Technology","Operations"]},{"name":"laptop","label":"Laptop needed","type":"checkbox"}],"stages":[{"manager":true}],"tasks":[{"name":"Set up account","team":"IT"},{"name":"Prepare badge","team":"Facilities"},{"name":"Assign equipment","team":"IT","asset":true,"when":"laptop","equals":true}]}');
create table delegation(person text references people, substitute text references people, starts timestamptz not null,
 ends timestamptz not null,primary key(person,substitute), check(person<>substitute and ends>starts));
create table approvals(
 record text references work, stage int, required int not null check(required>0), status text not null,
 opened timestamptz not null, deadline timestamptz not null, closed timestamptz, primary key(record,stage)
);
create table seats(
 record text,stage int, voter text references people, decision text, decided_by text references people,
 decided_at timestamptz, reason text,primary key(record,stage,voter),foreign key(record,stage) references approvals,
 unique(record,stage,decided_by)
);
create table tasks(
 id bigint generated always as identity primary key, record text references work, title text not null,
 team text not null,status text not null,mandatory boolean not null, requires_asset boolean not null,
 requires_evidence boolean not null,evidence text,asset text references work, due timestamptz not null,
 completed timestamptz, prior bigint references tasks
);
create index on tasks(team,status);
create table surveys(
 record text primary key references work, requester text references people, due timestamptz not null,
 invited timestamptz, expires timestamptz not null, reminded boolean default false, score int check(score between 1 and 5),
 comment text, responded timestamptz
);
