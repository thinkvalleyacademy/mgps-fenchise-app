#!/usr/bin/env bash
# One-shot install / full redeploy of every MGPS stack on this server, in order:
#   networks -> postgres -> traefik (edge) -> school management -> public website
#
#   cd <repo>/docker-files && ./deploy-all.sh
#
# First run: creates any missing .env files with freshly generated secrets
# (on the server only — nothing is printed). Later runs reuse them.
# Day-to-day you can instead run just one stack's own deploy.sh.
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
SOURCE_DIR="$(cd "${ROOT}/.." && pwd)"

export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"
if [[ -z "${DOCKER_HOST:-}" && -S "${XDG_RUNTIME_DIR}/docker.sock" ]]; then
  export DOCKER_HOST="unix://${XDG_RUNTIME_DIR}/docker.sock"
fi
docker info >/dev/null 2>&1 || { echo "Docker is not reachable (rootless: systemctl --user start docker)" >&2; exit 1; }

gen() { openssl rand -base64 32 | tr -d '\n'; }
genhex() { openssl rand -hex 24 | tr -d '\n'; }

# --- .env files -------------------------------------------------------------
PG_ENV="${ROOT}/postgres/.env"
APP_ENV="${ROOT}/application/production/.env"
PUB_ENV="${ROOT}/mgps-public/.env"

if [[ ! -f "${PG_ENV}" ]]; then
  echo "Creating ${PG_ENV} with a generated POSTGRES_PASSWORD"
  sed -e "s|^POSTGRES_PASSWORD=.*|POSTGRES_PASSWORD=$(genhex)|" \
      -e "s|^PGADMIN_PASSWORD=.*|PGADMIN_PASSWORD=$(genhex)|" \
      "${ROOT}/postgres/.env.example" > "${PG_ENV}"
  chmod 600 "${PG_ENV}"
fi
PG_PASSWORD="$(grep -E '^POSTGRES_PASSWORD=' "${PG_ENV}" | cut -d= -f2-)"

if [[ ! -f "${APP_ENV}" ]]; then
  echo "Creating ${APP_ENV} with generated JWT_SECRET / ENCRYPTION_KEY / SETUP_TOKEN"
  sed -e "s|^DB_PASSWORD=.*|DB_PASSWORD=${PG_PASSWORD}|" \
      -e "s|^JWT_SECRET=.*|JWT_SECRET=$(gen)|" \
      -e "s|^ENCRYPTION_KEY=.*|ENCRYPTION_KEY=$(gen)|" \
      -e "s|^SETUP_TOKEN=.*|SETUP_TOKEN=$(genhex)|" \
      "${ROOT}/application/production/.env.example" > "${APP_ENV}"
  chmod 600 "${APP_ENV}"
fi

[[ -f "${PUB_ENV}" ]] || cp "${ROOT}/mgps-public/.env.example" "${PUB_ENV}"

# --- code -------------------------------------------------------------------
if [[ "${SKIP_PULL:-0}" != "1" ]] && git -C "${SOURCE_DIR}" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  echo "== git pull"
  GIT_TERMINAL_PROMPT=0 timeout 60 git -C "${SOURCE_DIR}" pull --ff-only
fi
export SKIP_PULL=1   # sub-scripts must not pull again

# --- networks -----------------------------------------------------------------
for net in mgps-shared mgps-edge; do
  docker network inspect "${net}" >/dev/null 2>&1 || { echo "== creating network ${net}"; docker network create "${net}" >/dev/null; }
done

# --- postgres -----------------------------------------------------------------
echo "== postgres"
( cd "${ROOT}/postgres" && docker compose up -d postgres )
for _ in $(seq 1 30); do
  [[ "$(docker inspect -f '{{.State.Health.Status}}' mgps-postgres 2>/dev/null)" == "healthy" ]] && break
  sleep 2
done
[[ "$(docker inspect -f '{{.State.Health.Status}}' mgps-postgres)" == "healthy" ]] || { echo "postgres not healthy" >&2; exit 1; }

# --- traefik ------------------------------------------------------------------
echo "== traefik"
( cd "${ROOT}/traefik" && docker compose up -d )

# --- apps ---------------------------------------------------------------------
echo "== school management"
"${ROOT}/application/production/deploy.sh"

echo "== public website"
"${ROOT}/mgps-public/deploy.sh"

# --- nightly backup (user crontab, idempotent; see postgres/backup/README.md) ---
mkdir -p "$HOME/mgpsv2/backups"
if ! crontab -l 2>/dev/null | grep -qF "postgres/backup/backup.sh"; then
  echo "== installing nightly backup cron (02:15) -> ~/mgpsv2/backups"
  ( crontab -l 2>/dev/null || true   # exits 1 when the crontab is empty
    echo "15 2 * * * BACKUP_DIR=\$HOME/mgpsv2/backups ${ROOT}/postgres/backup/backup.sh >> \$HOME/mgpsv2/backups/backup.log 2>&1"
  ) | crontab -
fi

# --- smoke test through Traefik --------------------------------------------------
echo "== smoke test via Traefik (127.0.0.1:6090)"
for h in mgpsfren.thinkvalleysoftwares.in mothersgoose.in www.mothersgoose.in; do
  printf '  %-36s %s\n' "$h" "$(curl -s -o /dev/null -m 5 -w '%{http_code}' -H "Host: $h" http://127.0.0.1:6090/)"
done
printf '  %-36s %s\n' "mgpsfren /api/actuator/health" "$(curl -s -m 5 -H 'Host: mgpsfren.thinkvalleysoftwares.in' http://127.0.0.1:6090/api/actuator/health)"
echo "Done."
