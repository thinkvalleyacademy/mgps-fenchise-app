# Deployment

Production runs on the `tvadev` server (`ssh mgps01@100.101.103.63`) in the
**rootless Docker** of the `mgps01` user (no sudo needed for day-to-day work).

| Site | URL | Container (127.0.0.1 port) |
|---|---|---|
| Public website | https://mothersgoose.in | `mgps-public` (6079) |
| School management | https://mgpsfren.thinkvalleysoftwares.in | `mgps-prod` nginx-proxy (6080) |

## Traffic path

```
mgpsfren.thinkvalleysoftwares.in
  browser ─► Cloudflare ─► cloudflared (system service, /etc/cloudflared/config.yml)
          ─► 127.0.0.1:6090  Traefik  (docker-files/traefik, routes in dynamic/mgps.yml)
          ─► mgps-prod-proxy:80 ─► frontend / backend:8080

mothersgoose.in (a different Cloudflare account, so its own tunnel)
  browser ─► Cloudflare ─► mgps-mothersgoose-tunnel container (docker-files/cloudflared-mothersgoose)
          ─► mgps-traefik:80 on the mgps-edge network
             ├─ mothersgoose.in/api/enquiries  ─► mgps-prod-proxy:80 (enquiry form)
             ├─ mothersgoose.in                ─► mgps-public-web:80
             └─ www.mothersgoose.in            ─► 301 https://mothersgoose.in
```

Postgres (`mgps-postgres`) has no host port; it is reachable only on the
`mgps-shared` Docker network. All published ports bind to `127.0.0.1`.

## Layout on the server

```
~/mgpsv2/code/mgpsfren/mgps-fenchise-app   git checkout everything is built and run from
  docker-files/postgres/.env               POSTGRES_PASSWORD           (chmod 600, generated)
  docker-files/application/production/.env DB_PASSWORD, JWT_SECRET, ENCRYPTION_KEY, SETUP_TOKEN
  docker-files/application/production/logs backend + nginx logs
~/mgpsv2/backups                           nightly dumps (cron 02:15, 14 days)
~/mgpsv2/logs/deploy-all.log               last full deploy output
```

`.env` files are generated on the server by `deploy-all.sh` and never committed.
**Never change `ENCRYPTION_KEY`** once data exists: encrypted fields become unreadable.

## Deploying

```bash
ssh mgps01@100.101.103.63
cd ~/mgpsv2/code/mgpsfren/mgps-fenchise-app

./docker-files/deploy-all.sh                       # everything, in order (idempotent)
./docker-files/application/production/deploy.sh   # school management only
./docker-files/mgps-public/deploy.sh               # public website only
```

Each script does `git pull --ff-only`, builds, recreates changed containers and
waits for a health check. Set `SKIP_PULL=1` to deploy the current checkout as-is.

## First super admin

`POST /api/setup/superadmin` only works once, and only with the setup token:

```bash
grep ^SETUP_TOKEN docker-files/application/production/.env
```

Open https://mgpsfren.thinkvalleysoftwares.in/setup/superadmin and paste it into
"Setup token", or send it as the `X-Setup-Token` header.

## Cloudflare tunnels

**mgpsfren.thinkvalleysoftwares.in** uses the system tunnel (needs root, one-time).
`/etc/cloudflared/config.yml` ingress entry, above the final `- service: http_status:404`:

```yaml
  - hostname: mgpsfren.thinkvalleysoftwares.in
    service: http://127.0.0.1:6090
```

```bash
sudo cloudflared tunnel ingress validate --config /etc/cloudflared/config.yml
sudo systemctl restart cloudflared
```

**mothersgoose.in** uses the remotely managed "mothersgoose" tunnel in its own
Cloudflare account. Its connector runs in mgps01's Docker; the token lives in
`~/mgpsv2/mothersgoose-tunnel.env` (chmod 600, never committed). Public hostnames
(`mothersgoose.in`, `www.mothersgoose.in` → `http://mgps-traefik:80`) are set in the
Cloudflare dashboard. See `docker-files/cloudflared-mothersgoose/docker-compose.yml`.

In the Cloudflare dashboard for both zones set SSL/TLS mode to **Full** and
enable "Always Use HTTPS".

## Operations

```bash
docker ps                                                     # all containers
cd docker-files/application/production && docker compose logs -f backend
docker logs -f mgps-traefik                                   # access log incl. CF-Connecting-IP
curl -s -H 'Host: mgpsfren.thinkvalleysoftwares.in' http://127.0.0.1:6090/api/actuator/health
docker exec -it mgps-postgres psql -U postgres -d mgps_master # DB shell
```

Backups and restore: see `docker-files/postgres/backup/README.md`
(on this server `BACKUP_DIR=~/mgpsv2/backups`; keep a copy off the server).

Rootless Docker is a systemd *user* service with linger enabled, so it and
all containers (`restart: unless-stopped`) come back after a reboot:
`systemctl --user status docker`.

## Local development

```bash
docker network create mgps-shared
cd docker-files/postgres && cp .env.example .env   # set POSTGRES_PASSWORD
docker compose up -d
cd mgpsfren-backend && mvn spring-boot:run          # profile: localhost
cd mgpsfren-frontend && npm run dev
```
