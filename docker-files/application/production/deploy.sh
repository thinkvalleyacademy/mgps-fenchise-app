#!/usr/bin/env bash
# Deploy / redeploy the school-management stack (backend + frontend + nginx-proxy).
#
#   cd <repo>/docker-files/application/production && ./deploy.sh
#
# Steps: git pull (ff-only) -> build images -> recreate changed containers ->
# wait until https-facing health check passes. Postgres and the public website
# are separate compose projects and are not touched.
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
SOURCE_DIR="${SOURCE_DIR:-$(cd "${DEPLOY_DIR}/../../.." && pwd)}"
GIT_PULL_TIMEOUT="${GIT_PULL_TIMEOUT:-60}"
SKIP_PULL="${SKIP_PULL:-0}"
HEALTH_TIMEOUT="${HEALTH_TIMEOUT:-240}"

# Rootless Docker (this server's mgps01 user) when no DOCKER_HOST is set.
export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"
if [[ -z "${DOCKER_HOST:-}" && -S "${XDG_RUNTIME_DIR}/docker.sock" ]]; then
  export DOCKER_HOST="unix://${XDG_RUNTIME_DIR}/docker.sock"
fi

cd "${DEPLOY_DIR}"
if [[ ! -f .env ]]; then
  echo "No .env in ${DEPLOY_DIR} — cp .env.example .env and fill it in first." >&2
  exit 1
fi
# shellcheck disable=SC1091
set -a; . ./.env; set +a

echo "[1/4] Updating code in ${SOURCE_DIR}"
if [[ "${SKIP_PULL}" != "1" ]] && git -C "${SOURCE_DIR}" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  if ! GIT_TERMINAL_PROMPT=0 timeout "${GIT_PULL_TIMEOUT}" git -C "${SOURCE_DIR}" pull --ff-only; then
    echo "git pull failed or timed out after ${GIT_PULL_TIMEOUT}s (credentials, or a diverged branch)." >&2
    echo "Fix with 'cd ${SOURCE_DIR} && git status && git pull', then re-run." >&2
    exit 1
  fi
  git -C "${SOURCE_DIR}" log -1 --format='      now at %h %s'
else
  echo "      skipped"
fi

for net in "${DB_NETWORK_NAME:-mgps-shared}" "${EDGE_NETWORK_NAME:-mgps-edge}"; do
  docker network inspect "${net}" >/dev/null 2>&1 || docker network create "${net}" >/dev/null
done
if ! docker inspect mgps-postgres >/dev/null 2>&1; then
  echo "Postgres (mgps-postgres) is not running — start ../../postgres first, or use ../../deploy-all.sh." >&2
  exit 1
fi

mkdir -p "${APP_LOG_DIR:-./logs}/backend" "${APP_LOG_DIR:-./logs}/nginx"

echo "[2/4] Building images"
docker compose build

echo "[3/4] Starting services (only changed containers are recreated)"
docker compose up -d --remove-orphans
# nginx-proxy.conf is bind-mounted as a single file: a git checkout replaces the file, and
# the running container keeps reading the old copy. Restart nginx when its config moved on.
conf_sum="$(sha256sum nginx-proxy.conf | cut -d' ' -f1)"
running_sum="$(docker compose exec -T nginx-proxy sha256sum /etc/nginx/conf.d/default.conf 2>/dev/null | cut -d' ' -f1 || true)"
if [ -n "$running_sum" ] && [ "$conf_sum" != "$running_sum" ]; then
  echo "      nginx-proxy.conf changed: restarting nginx-proxy"
  docker compose restart nginx-proxy
fi

echo "[4/4] Waiting for backend health via nginx-proxy"
url="http://127.0.0.1:${PROXY_PORT:-6080}/api/actuator/health"
deadline=$((SECONDS + HEALTH_TIMEOUT))
until curl -fsS -m 5 "${url}" 2>/dev/null | grep -q '"UP"'; do
  if (( SECONDS > deadline )); then
    echo "Backend not healthy after ${HEALTH_TIMEOUT}s. Recent logs:" >&2
    docker compose logs --tail=80 backend >&2
    exit 1
  fi
  sleep 5
done
docker compose ps
echo "Deployed. Health: ${url} is UP"
