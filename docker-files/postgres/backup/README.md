# Database backups

`backup.sh` dumps `mgps_master` and every school database separately (pg_dump
custom format), plus roles in `globals.sql`, into `/var/backups/mgps/<date_time>/`.
Backups older than 14 days are deleted. Each school can be restored on its own.

## Set up (once, on the server, as the deploy user)

```bash
sudo mkdir -p /var/backups/mgps /var/lib/node_exporter/textfile_collector
sudo chown mgps01:mgps01 /var/backups/mgps /var/lib/node_exporter/textfile_collector

# Try it once by hand
~/mgpsv2/repo/docker-files/postgres/backup/backup.sh

# Every night at 02:15
( crontab -l 2>/dev/null; echo '15 2 * * * $HOME/mgpsv2/repo/docker-files/postgres/backup/backup.sh >> /var/log/mgps/backup.log 2>&1' ) | crontab -
```

Settings (environment variables): `PG_CONTAINER` (default `mgps-postgres`),
`BACKUP_DIR`, `RETENTION_DAYS` (14), `RCLONE_REMOTE` for an off-server copy,
for example `b2:mgps-backups` after `rclone config`. Keep at least one copy
off the server: a disk failure takes local backups with it.

## Alerts

When `/var/lib/node_exporter/textfile_collector` exists, each run writes
`mgps_backup.prom`. Prometheus fires `BackupMissing` after 36 hours with no
good backup and `BackupFailedDatabases` when any database failed
(`docker-files/monitoring-logging/prometheus/alerts.yml`).

## Restore

```bash
# Inspect first: restore into a new database name
./restore.sh /var/backups/mgps/2026-11-29_0215/<school_db>.dump <school_db>_check

# Replace a live database (stop the backend first)
docker compose -f ~/mgpsv2/repo/docker-files/application/production/docker-compose.yml stop backend
./restore.sh /var/backups/mgps/2026-11-29_0215/mgps_master.dump
docker compose -f ~/mgpsv2/repo/docker-files/application/production/docker-compose.yml start backend
```

The script asks you to type the database name before it drops anything.
Test a restore every few months; an untested backup is a guess.
