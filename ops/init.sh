#!/bin/sh
set -eu
psql -v ON_ERROR_STOP=1 -U postgres -d desk <<'SQL'
\getenv pass APP_PASSWORD
create user desk_app password :'pass';
grant usage,create on schema public to desk_app;
SQL
