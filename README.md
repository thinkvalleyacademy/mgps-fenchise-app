# MGPS Franchise School Management System

Multi-tenant school management for the Mother's Goose Play School franchise, plus the
public website.

| Folder | What | Live at |
|---|---|---|
| `mgpsfren-backend/` | Spring Boot 3.2, Java 21. Master DB `mgps_master` + one Flyway-managed DB per school | `/api` behind the SMS site |
| `mgpsfren-frontend/` | School management UI (React, TypeScript, Vite) | https://mgpsfren.thinkvalleysoftwares.in |
| `mgps-public-frontend/` | Public website (Create React App) | https://mothersgoose.in |
| `docker-files/` | Compose stacks and deploy scripts: postgres, traefik, SMS, public site, mothersgoose tunnel, demo seeder, optional monitoring | |
| `docs/` | Architecture, database, API, coding standards, curriculum, deployment. Old phase reports in `docs/archive/` | |

## Deploy

Everything runs on the server in rootless Docker. See [docs/deployment.md](docs/deployment.md).

```bash
ssh mgps01@100.101.103.63
cd ~/mgpsv2/code/mgpsfren/mgps-fenchise-app
./docker-files/application/production/deploy.sh   # school management
./docker-files/mgps-public/deploy.sh               # public website
```

Demo data: `docker-files/demo/seed_demo.sh` (`--reset-all` to rebuild, `--remove` to delete).

## Local development

```bash
docker network create mgps-shared
cd docker-files/postgres && cp .env.example .env && docker compose up -d
cd mgpsfren-backend && mvn spring-boot:run          # :8080, profile localhost
cd mgpsfren-frontend && npm install && npm run dev  # :3000
```

CI (`.github/workflows/ci.yml`) runs `mvn verify` and the admin frontend build on every PR.

## Progress

[MODULE_TRACKING.md](MODULE_TRACKING.md) tracks module status. Requirements:
[mgpsfren-backend/MGPS-requirement-doc.md](mgpsfren-backend/MGPS-requirement-doc.md).
