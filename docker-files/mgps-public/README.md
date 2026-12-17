# Public website — mothersgoose.in

Builds `mgps-public-frontend` (CRA) into nginx and serves it on
`127.0.0.1:6079` and as `mgps-public-web` on the `mgps-edge` network.
Traefik (`../traefik`) routes `mothersgoose.in` here, redirects `www.` to the
apex, and sends `mothersgoose.in/api/enquiries` (the admission form) to the
school-management backend.

```bash
cd ~/mgpsv2/code/mgpsfren/mgps-fenchise-app/docker-files/mgps-public
./deploy.sh
```

Health check: `curl http://127.0.0.1:6079/healthz`. Full runbook: `docs/deployment.md`.
