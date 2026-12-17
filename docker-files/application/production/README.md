# School management — production stack

backend (Spring Boot) + frontend (Vite build on nginx) + nginx-proxy, served at
https://mgpsfren.thinkvalleysoftwares.in through Traefik (`../../traefik`).

```bash
cd ~/mgpsv2/code/mgpsfren/mgps-fenchise-app/docker-files/application/production
./deploy.sh            # pull, build, recreate, wait for /api/actuator/health
```

- First time: run `../../deploy-all.sh` instead — it creates `.env` with
  generated secrets, the Docker networks, Postgres and Traefik.
- `.env` keys: see `.env.example`. `DB_PASSWORD` must equal
  `POSTGRES_PASSWORD` in `../../postgres/.env`.
- nginx-proxy listens on `127.0.0.1:6080` and as `mgps-prod-proxy` on the
  `mgps-edge` network. It blocks `/api/actuator/*` (except health), rate-limits
  login / setup / enquiries per real client IP (`CF-Connecting-IP`).
- Logs: `./logs/backend/mgps.log`, `./logs/nginx/access.log`.
- A second environment: copy this folder, set `COMPOSE_PROJECT_NAME`,
  `APP_NETWORK_NAME`, `PROXY_PORT`, `EDGE_ALIAS`, `DB_NAME` and new secrets in
  its `.env`, and add a Traefik route for it.

Full runbook: `docs/deployment.md`.
