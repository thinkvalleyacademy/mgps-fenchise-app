#!/usr/bin/env bash
# Restore one database from a backup made by backup.sh.
#
#   ./restore.sh /var/backups/mgps/2026-11-29_0215/mgps_master.dump            # same name
#   ./restore.sh /var/backups/mgps/2026-11-29_0215/school_abc.dump school_abc_check   # into a new DB to inspect first
#
# Restoring over a live database drops and recreates it, so stop the backend first:
#   docker compose -f docker-files/application/production/docker-compose.yml stop backend
set -euo pipefail

PG_CONTAINER="${PG_CONTAINER:-mgps-postgres}"
PG_USER="${PG_USER:-postgres}"

dump="${1:?usage: restore.sh <file.dump> [target_db]}"
db="${2:-$(basename "$dump" .dump)}"

if [[ ! "$db" =~ ^[a-zA-Z0-9_]+$ ]]; then
  echo "Refusing unusual database name: $db" >&2
  exit 1
fi

read -r -p "This replaces database '$db' in $PG_CONTAINER. Type the database name to continue: " confirm
[ "$confirm" = "$db" ] || { echo "Cancelled."; exit 1; }

docker exec "$PG_CONTAINER" psql -U "$PG_USER" -d postgres -v ON_ERROR_STOP=1 \
  -c "DROP DATABASE IF EXISTS \"$db\" WITH (FORCE)" -c "CREATE DATABASE \"$db\""
docker exec -i "$PG_CONTAINER" pg_restore -U "$PG_USER" -d "$db" --no-owner --exit-on-error < "$dump"
echo "Restored $dump into $db"
