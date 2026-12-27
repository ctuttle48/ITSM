update settings set value=value||'{"AST":true,"CI":true,"CHG":true,"PRB":true,"KB":true}'::jsonb where name='modules';
insert into settings values ('change','{"block":true,"blackouts":[],"freezes":[],"maintenance":[],"manager":"lead","emergency":"lead","reviewers":["lead","reviewer"],"percent":50,"templates":{"patch":{"active":true,"version":1,"maxHours":2,"risk":"Low","group":"IT"}}}',1);
create unique index unique_tag on work(lower(data->>'tag')) where kind='AST';
create unique index unique_serial on work(lower(data->>'serial')) where kind='AST' and coalesce(data->>'serial','')<>'';
create index on work using gin(to_tsvector('english',coalesce(data->'published'->>'article','')));
create table revisions(id text references work, revision int, content jsonb not null, editor text not null, at timestamptz not null,primary key(id,revision));
create table ratings(id text references work, actor text references people, helpful boolean not null, primary key(id,actor));
create table activity(id text references work, at timestamptz not null, actor text references people, event text);
create table custody(asset text references work,holder text references people,assigned timestamptz not null,ended timestamptz,primary key(asset,assigned));
create unique index one_holder on custody(asset) where ended is null;
create table licenses(asset text references work, holder text references people,assigned timestamptz not null,primary key(asset,holder));

