#!/usr/bin/env bash
# Every few minutes (cron, as the deploy user): are the school app and the public website
# up, and did last night's database backup finish? Emails ALERT_EMAIL when a check starts
# failing and again when it recovers - never on every run - through the same SMTP relay
# the app uses (MAIL_* in the production .env).
#
#   */5 * * * * /home/mgps01/mgpsv2/code/mgpsfren/mgps-fenchise-app/docker-files/monitoring-logging/watchdog/watchdog.sh >> $HOME/mgpsv2/logs/watchdog.log 2>&1
#
# The .env is read line by line, never sourced, and the SMTP password is passed to curl
# on stdin so it does not show up in the process list.
set -uo pipefail
umask 077

ENV_FILE="${ENV_FILE:-$HOME/mgpsv2/code/mgpsfren/mgps-fenchise-app/docker-files/application/production/.env}"
BACKUP_DIR="${BACKUP_DIR:-$HOME/mgpsv2/backups}"
STATE_DIR="${STATE_DIR:-$HOME/mgpsv2/logs/watchdog-state}"
BACKUP_MAX_AGE_HOURS="${BACKUP_MAX_AGE_HOURS:-26}"
mkdir -p "$STATE_DIR"

env_get() {
  [ -r "$ENV_FILE" ] || return 0
  grep -E "^$1=" "$ENV_FILE" | tail -1 | cut -d= -f2- | sed -E 's/^["'\'']//; s/["'\'']$//'
}

MAIL_HOST="$(env_get MAIL_HOST)"
MAIL_PORT="$(env_get MAIL_PORT)"; MAIL_PORT="${MAIL_PORT:-587}"
MAIL_USERNAME="$(env_get MAIL_USERNAME)"
MAIL_PASSWORD="$(env_get MAIL_PASSWORD)"
MAIL_FROM="$(env_get MAIL_FROM)"
ALERT_EMAIL="$(env_get ALERT_EMAIL)"

send_mail() {
  local subject="$1" body="$2"
  if [ -z "$MAIL_HOST" ] || [ -z "$MAIL_FROM" ] || [ -z "$ALERT_EMAIL" ]; then
    echo "$(date -Is) (no email set up) $subject"
    return 0
  fi
  local msg
  msg="$(printf 'From: MGPS server <%s>\r\nTo: %s\r\nSubject: %s\r\nDate: %s\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n%s\r\n' \
    "$MAIL_FROM" "$ALERT_EMAIL" "$subject" "$(date -R)" "$body")"
  if printf 'user = "%s:%s"\n' "$MAIL_USERNAME" "$MAIL_PASSWORD" | curl -sS --max-time 30 -K - \
      --url "smtp://$MAIL_HOST:$MAIL_PORT" --ssl-reqd \
      --mail-from "$MAIL_FROM" --mail-rcpt "$ALERT_EMAIL" --upload-file <(printf '%s' "$msg") >/dev/null; then
    echo "$(date -Is) emailed: $subject"
  else
    echo "$(date -Is) EMAIL FAILED: $subject"
  fi
}

# check <name> <ok:0|1> <detail>: alert only when the state changes.
check() {
  local name="$1" ok="$2" detail="$3" file="$STATE_DIR/$1" before="ok"
  [ -f "$file" ] && before="$(cat "$file")"
  if [ "$ok" = "1" ]; then
    if [ "$before" = "down" ]; then
      send_mail "Recovered: $name" "$name is working again. $(date '+%d %b %Y %H:%M')"
    fi
    echo ok > "$file"
  else
    if [ "$before" != "down" ]; then
      send_mail "Problem: $name" "$detail

Checked at $(date '+%d %b %Y %H:%M') on $(hostname). You will get another email when it recovers."
    fi
    echo down > "$file"
  fi
}

http_ok() {
  # Two tries a few seconds apart, so one slow answer is not an alert.
  local url="$1" body
  for _ in 1 2; do
    body="$(curl -s --max-time 15 "$url")" && case "$body" in *UP*|*'<html'*|*'<!doctype'*|*'<!DOCTYPE'*) return 0;; esac
    sleep 5
  done
  return 1
}

if http_ok "http://127.0.0.1:6080/api/actuator/health"; then
  check "school app (server)" 1 ""
else
  check "school app (server)" 0 "The school app on the server is not answering its health check. Look at: docker ps, and ~/mgpsv2/code/mgpsfren/mgps-fenchise-app/docker-files/application/production/logs."
fi

if http_ok "https://mgpsfren.thinkvalleysoftwares.in/api/actuator/health"; then
  check "school app (internet)" 1 ""
else
  check "school app (internet)" 0 "https://mgpsfren.thinkvalleysoftwares.in cannot be reached from outside. If the server check is fine, the Cloudflare tunnel or Traefik is the likely cause."
fi

if http_ok "https://mothersgoose.in/"; then
  check "public website" 1 ""
else
  check "public website" 0 "https://mothersgoose.in cannot be reached. Check the website container and its Cloudflare tunnel."
fi

latest="$(ls -1d "$BACKUP_DIR"/20*_* 2>/dev/null | sort | tail -1)"
if [ -n "$latest" ] && [ -n "$(find "$latest" -maxdepth 0 -mmin -$((BACKUP_MAX_AGE_HOURS * 60)))" ] \
   && tail -1 "$BACKUP_DIR/backup.log" 2>/dev/null | grep -q " DONE "; then
  check "nightly backup" 1 ""
else
  check "nightly backup" 0 "No finished database backup in the last $BACKUP_MAX_AGE_HOURS hours. Last backup folder: ${latest:-none}. Last log line: $(tail -1 "$BACKUP_DIR/backup.log" 2>/dev/null)"
fi
