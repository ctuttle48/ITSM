#!/bin/sh
set -eu
umask 077
test "$INTERVAL_SECONDS" -ge 60
test "$RETAIN_DAYS" -gt 0
while :; do
  start=$(date +%s)
  out=/archives/desk-$(date -u +%Y%m%dT%H%M%SZ).dump
  result=failed
  if pg_dump --format=custom --no-owner --exclude-table-data=sessions --exclude-table-data=oidc_states --file="$out.partial" &&
     pg_restore --list "$out.partial" >/dev/null; then
    mv "$out.partial" "$out"
    result=complete
    find /archives -type f -name 'desk-*.dump' -mtime "+$RETAIN_DAYS" -delete
  else
    echo 'ALERT service center database backup failed' >&2
  fi
  psql -v ON_ERROR_STOP=1 -c "insert into backup_log values(gen_random_uuid(),to_timestamp($start),'$result',$(($(date +%s)-start))*1000)"
  sleep "$INTERVAL_SECONDS"
done
