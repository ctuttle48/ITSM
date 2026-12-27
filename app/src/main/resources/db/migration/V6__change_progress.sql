-- Publishing a status never grants read access to the underlying change.
create table change_updates (
  change_id text not null references work(id),
  ticket text not null references work(id),
  active boolean not null,
  changed timestamptz not null,
  primary key (change_id, ticket),
  check (change_id <> ticket)
);
create index changes_by_ticket on change_updates(ticket) where active;
