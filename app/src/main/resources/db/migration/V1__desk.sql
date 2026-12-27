create table people(
 id text primary key check(id ~ '^[a-z][a-z0-9_-]{0,48}$'), name text not null, email text unique not null,
 active boolean not null default true, password_hash text, profile jsonb not null, revision integer not null default 1
);
create table sessions(token text primary key, actor text not null references people, expires timestamptz not null);
create table settings(name text primary key, value jsonb not null, version integer not null default 1);
create table history(
 seq bigint generated always as identity primary key, at timestamptz not null, actor text not null, object_id text not null,
 action text not null, reason text not null, source text not null, previous jsonb, following jsonb
);
create index audit_lookup on history(object_id,at);
create index audit_person on history(actor,at);
create function no_rewrite() returns trigger language plpgsql as $$
begin raise exception 'Append only'; end $$;
create trigger protect_history before update or delete or truncate on history for each statement execute function no_rewrite();
create sequence work_seq;
create table work(
 id text primary key, kind text not null, title text not null check(length(title) between 1 and 180),
 requester text not null references people, team text not null, owner text references people, service text not null,
 state text not null, priority text not null, created timestamptz not null, updated timestamptz not null,
 version int not null default 1, data jsonb not null, external_id text, unique(kind,external_id)
);
create index by_queue on work(team,state,created);
create index by_requester on work(requester,created);
create index by_module on work(kind,updated);
create table replies(
 id bigint generated always as identity primary key, record text references work not null, actor text not null,
 sent timestamptz not null, private boolean not null, body text not null
);
create index on replies(record,sent);
create table files(
 id uuid primary key, record text references work not null, reply bigint not null references replies, name text not null,
 content bytea not null, created timestamptz not null
);
create table edges(src text references work, dst text references work, relation text not null, created timestamptz not null,
 primary key(src,dst,relation),check(src<>dst));
create index on edges(dst);
create table commands(actor text not null, key text not null, fingerprint text not null, record text not null references work,primary key(actor,key));
create table notices(
 id bigint generated always as identity primary key, event text not null, recipient text not null references people,
 ref text not null, message text not null, created timestamptz not null, unique(event,recipient)
);
create index on notices(recipient,created desc);
create table jobs(
 id bigint generated always as identity primary key, token text unique not null, kind text not null, payload jsonb not null,
 due timestamptz not null, attempts integer not null default 0, state text not null default 'waiting', error text
);
create index ready_jobs on jobs(state,due);
insert into settings(name,value) values
 ('organization','{"name":"IT Service Center","zone":"America/Chicago","fileKB":1024,"timeoutMinutes":60,"autoCloseHours":72,"theme":"#002d3f","groups":{"Desk":"lead","Infrastructure":"lead","Facilities":"facilities","IT":"tech"},"escalate":"lead","departments":["Operations","Technology"],"services":["Workplace","Network","Applications"],"locations":["HQ","Branch"]}'),
 ('modules','{"INC":true}'),
 ('routing','{"fallback":"Desk","rules":[{"service":"Network","team":"Infrastructure"}]}'),
 ('priority','{"High":{"High":"P1","Medium":"P2","Low":"P3"},"Medium":{"High":"P2","Medium":"P3","Low":"P4"},"Low":{"High":"P3","Medium":"P4","Low":"P4"}}'),
 ('sla','{"thresholds":[75,90,100],"calendars":{"Always":{"zone":"UTC","all":true},"Office":{"zone":"America/Chicago","days":[1,2,3,4,5],"opens":"08:00","closes":"17:00","holidays":[]}},"rules":[
 {"priority":"P1","kind":"INC","first":15,"finish":240,"calendar":"Always"},
 {"priority":"P2","kind":"INC","first":30,"finish":480,"calendar":"Office"},
 {"priority":"P3","kind":"INC","first":240,"finish":1440,"calendar":"Office"},
 {"priority":"P4","kind":"INC","first":480,"finish":2400,"calendar":"Office"},
 {"kind":"REQ","first":480,"finish":2400,"calendar":"Office"},
 {"first":480,"finish":2400,"calendar":"Office"}]}'),
 ('notifications','{"email":true,"maxAttempts":3,"reminderHours":24,"templates":{"opened":"{id} was received.","assigned":"{id} was assigned.","reply":"A new public reply is available on {id}.","escalation":"{id} has reached an SLA threshold.","approval":"Your decision is needed for {id}.","reminder":"{id} needs your attention.","status":"{id} is now {state}.","survey":"Rate your experience on {id}.","major":"An approved update is available on {id}."}}');
