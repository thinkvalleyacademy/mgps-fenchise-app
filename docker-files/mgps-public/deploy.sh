#!/usr/bin/env bash
# Deploy / redeploy the public website (mothersgoose.in).
#
#   cd <repo>/docker-files/mgps-public && ./deploy.sh
set -euo pipefail

DEPLOY_DIR="$(cd "$(dirname "$0")" && pwd)"
SOURCE_DIR="${SOURCE_DIR:-$(cd "${DEPLOY_DIR}/../.." && pwd)}"
SKIP_PULL="${SKIP_PULL:-0}"

export XDG_RUNTIME_DIR="${XDG_RUNTIME_DIR:-/run/user/$(id -u)}"
if [[ -z "${DOCKER_HOST:-}" && -S "${XDG_RUNTIME_DIR}/docker.sock" ]]; then
  export DOCKER_HOST="unix://${XDG_RUNTIME_DIR}/docker.sock"
fi

cd "${DEPLOY_DIR}"
# shellcheck disable=SC1091
[[ -f .env ]] && { set -a; . ./.env; set +a; }

echo "[1/3] Updating code in ${SOURCE_DIR}"
if [[ "${SKIP_PULL}" != "1" ]] && git -C "${SOURCE_DIR}" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
  GIT_TERMINAL_PROMPT=0 timeout 60 git -C "${SOURCE_DIR}" pull --ff-only
else
  echo "      skipped"
fi

docker network inspect "${EDGE_NETWORK_NAME:-mgps-edge}" >/dev/null 2>&1 || docker network create "${EDGE_NETWORK_NAME:-mgps-edge}" >/dev/null

echo "[2/3] Building and starting public website"
docker compose up -d --build --remove-orphans

echo "[3/3] Checking"
url="http://127.0.0.1:${PUBLIC_PORT:-6079}/healthz"
for _ in $(seq 1 20); do
  if curl -fsS -m 3 "${url}" >/dev/null 2>&1; then
    docker compose ps
    echo "Deployed. ${url} OK"
    exit 0
  fi
  sleep 2
done
echo "Public website did not answer on ${url}" >&2
docker compose logs --tail=50 >&2
exit 1
