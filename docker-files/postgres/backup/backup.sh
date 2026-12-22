#!/usr/bin/env bash
# Nightly backup of the master database and every school (tenant) database.
#
# Each database is dumped separately in pg_dump's custom format, so one school
# can be restored without touching the others. Old backups are pruned after
# RETENTION_DAYS. When node-exporter's textfile collector directory exists, a
# metric is written so Prometheus can alert if backups stop (see
# docker-files/monitoring-logging/prometheus/alerts.yml).
#
# Usage (cron, as the deploy user):
#   15 2 * * * /home/mgps01/mgpsv2/repo/docker-files/postgres/backup/backup.sh >> /var/log/mgps/backup.log 2>&1
set -euo pipefail
# Dumps hold children's and parents' details: only the backup user may read them.
umask 077

PG_CONTAINER="${PG_CONTAINER:-mgps-postgres}"
PG_USER="${PG_USER:-postgres}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/mgps}"
RETENTION_DAYS="${RETENTION_DAYS:-14}"
# Optional: an rclone remote such as "b2:mgps-backups" for an off-server copy.
RCLONE_REMOTE="${RCLONE_REMOTE:-}"
TEXTFILE_DIR="${TEXTFILE_DIR:-/var/lib/node_exporter/textfile_collector}"

stamp="$(date +%Y-%m-%d_%H%M)"
target="$BACKUP_DIR/$stamp"
mkdir -p "$target"

psql_q() {
  docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d postgres -At -c "$1"
}

# Master plus every non-template database except the maintenance DB.
mapfile -t databases < <(psql_q "select datname from pg_database where not datistemplate and datname <> 'postgres' order by datname")

if [ "${#databases[@]}" -eq 0 ]; then
  echo "$(date -Is) ERROR no databases found in $PG_CONTAINER" >&2
  exit 1
fi

failed=0
for db in "${databases[@]}"; do
  out="$target/$db.dump"
  if docker exec "$PG_CONTAINER" pg_dump -U "$PG_USER" -Fc -d "$db" > "$out.partial"; then
    mv "$out.partial" "$out"
    echo "$(date -Is) OK   $db ($(du -h "$out" | cut -f1))"
  else
    rm -f "$out.partial"
    echo "$(date -Is) FAIL $db" >&2
    failed=$((failed + 1))
  fi
done

# Roles and passwords, needed to restore onto a fresh server.
docker exec "$PG_CONTAINER" pg_dumpall -U "$PG_USER" --globals-only > "$target/globals.sql"

if [ -n "$RCLONE_REMOTE" ]; then
  rclone copy "$target" "$RCLONE_REMOTE/$stamp" --quiet && echo "$(date -Is) OK   copied to $RCLONE_REMOTE/$stamp"
fi

find "$BACKUP_DIR" -mindepth 1 -maxdepth 1 -type d -mtime +"$RETENTION_DAYS" -exec rm -rf {} +

if [ -d "$TEXTFILE_DIR" ]; then
  {
    echo "# HELP mgps_backup_last_success_timestamp_seconds Unix time of the last backup run with no failed database."
    echo "# TYPE mgps_backup_last_success_timestamp_seconds gauge"
    if [ "$failed" -eq 0 ]; then
      echo "mgps_backup_last_success_timestamp_seconds $(date +%s)"
    else
      grep '^mgps_backup_last_success' "$TEXTFILE_DIR/mgps_backup.prom" 2>/dev/null || echo "mgps_backup_last_success_timestamp_seconds 0"
    fi
    echo "# HELP mgps_backup_failed_databases Databases that failed in the last backup run."
    echo "# TYPE mgps_backup_failed_databases gauge"
    echo "mgps_backup_failed_databases $failed"
  } > "$TEXTFILE_DIR/mgps_backup.prom.tmp" && mv "$TEXTFILE_DIR/mgps_backup.prom.tmp" "$TEXTFILE_DIR/mgps_backup.prom"
fi

if [ "$failed" -gt 0 ]; then
  echo "$(date -Is) ERROR $failed database(s) failed" >&2
  exit 1
fi
echo "$(date -Is) DONE ${#databases[@]} databases in $target"
