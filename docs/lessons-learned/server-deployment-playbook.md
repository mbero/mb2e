---
title: Server mode deployment — landscape and diagnostic playbooks
type: lesson
status: draft
updated: 2026-12-11
sources:
  - docker-compose.yml
  - .env.example
  - src/main/java/io/github/mbero/mb2e/ServerLauncher.java
  - deploy/backup/backup-database.sh
  - deploy/backup/restore-test.sh
  - deploy/observability/docker-compose.yml
  - .github/workflows/deploy.yml
  - deploy/cd/mb2e-deploy.sh
  - deploy/cd/mb2e-deploy-k8s.sh
  - deploy/k8s/overlays/mb2e/kustomization.yaml
  - .github/workflows/uptime.yml
tags: [server-mode, docker, operations]
---

# Server mode deployment — landscape and diagnostic playbooks

> The service runs in production on one VPS since 2026-12-06. Failure modes 1–4 come from local tests; failure modes 5–7 and Part 3 come from the production host.

## Part 1 — Current state

### What this component does

The container runs `mb2e serve`. It receives a GitHub push webhook and pushes the built site to the target repository. On the Mikrus VPS it runs since 2026-12-11 as a pod in the k3s namespace `mb2e`, with PostgreSQL and Artemis ([`k3s-on-mikrus.md`](../knowledge/k3s-on-mikrus.md)); the compose values below are the same in the manifests of `deploy/k8s/base/`.

### Configuration that matters

| Key | Current value | Where | Why it matters |
|---|---|---|---|
| `MB2E_WEBHOOK_SECRET` | at least 32 characters | `.env` | Must equal the secret of the GitHub webhook |
| `MB2E_GITHUB_TOKEN` | fine-grained token | `.env` | Needs read access to the notes and write access to the target |
| `MB2E_WORKSPACE` | `/var/lib/mb2e` | `docker-compose.yml` | One volume, one container |
| `stop_grace_period` | `75s` | `docker-compose.yml` | Longer than the 60 s that a run may need to finish |
| `mem_limit` | `768m` | `docker-compose.yml` | `-XX:MaxRAMPercentage=75` sizes the heap from the container limit; without one the JVM sees the whole host and grew to 877 MiB on a 4 GB VPS |
| `mem_limit` of `postgres`, `artemis` | `256m`, `512m` | `docker-compose.yml` | No service may take the memory of the whole host; the peaks were 56 MiB and 199 MiB |
| `logging` | `json-file`, `max-size 10m`, `max-file 5` for each service | `docker-compose.yml` | Without a limit the container log grows until the disk is full; read it with `docker logs <container>` |
| `MB2E_LOG_FILE` | `/var/lib/mb2e/logs/steps.log` | `docker-compose.yml` | The step lines and stack traces in the workspace volume; they survive a new image, unlike the container log. The file has no rotation; it grows by a few hundred bytes per step |
| `MB2E_DB_URL`, `MB2E_DB_USER`, `MB2E_DB_PASSWORD_FILE` | `postgres:5432/apps`, `mb2e`, `secrets/mb2e_db_password` | `docker-compose.yml` | The history; without the database the service does not start |
| `MB2E_VIDEO_BROKER_URL`, `MB2E_VIDEO_BROKER_USER`, `MB2E_VIDEO_BROKER_PASSWORD_FILE` | `artemis:61616`, `apps`, `secrets/broker_password` | `docker-compose.yml` | The video hand-over to mbve; a broker that does not answer gives `step=video-handoff outcome=failed`, never a failed deployment |
| Mikrus host | `deploy/Caddyfile.mikrus`, `deploy/docker-compose.mikrus.yml`, image `mb2e:prod` | VPS | The Mikrus proxy ends HTTPS and forwards plain HTTP from a public IPv6 address; Caddy on port 80 sets `X-Forwarded-Proto https`, or the OAuth callback starts with `http://`. The VPS has one vCPU, so the image comes from the workstation |
| OOM kills | a `mem_limit` on every service, a runtime limit below it (`GOMEMLIMIT`, Java heap) | both compose files | A service that reaches its limit is killed by the kernel with no graceful shutdown, and the provider reports every kill. Grafana 13 under 256 MiB was killed again and again on its first start. Watch "OOM kills in the last 24 hours" in Grafana |
| Observability | `deploy/observability/`, Grafana on `127.0.0.1:3000` | VPS | A separate compose; open Grafana through an SSH tunnel. In LXC, `/proc/meminfo` shows the memory limit of the reader, so Alloy runs without `mem_limit` (see [`observability.md`](../knowledge/observability.md)) |
| `MB2E_MANAGEMENT_PORT` | `8081` | `docker-compose.yml`, `deploy/k8s/base/mb2e.yaml` | JVM, HTTP and deployment metrics for Alloy, in k3s through the NodePort 30081; no public port. Check: `up{job="mb2e"}` is `1` in Grafana Explore |
| `secrets/` | mode `700`; the files keep the default mode | host folder | Compose mounts each file as it is; a file with mode `600` owned by root cannot be read by the container users |

---

## Part 2 — Diagnostic playbooks

### Shared toolkit

```bash
k3s kubectl -n mb2e get pods                         # production in k3s
k3s kubectl -n mb2e logs deploy/mb2e --tail 100
k3s kubectl -n mb2e exec deploy/mb2e -- curl -fsS http://127.0.0.1:8080/healthz
docker compose ps                                    # a local run or compose on a host without k3s
docker compose logs --tail 100 mb2e
curl -fsS http://127.0.0.1:8080/healthz
```

In k3s, read `docker compose logs <service>` below as `k3s kubectl -n mb2e logs <pod>`, and `docker compose ps` as `k3s kubectl -n mb2e get pods`.

### Failure mode 1 — the service does not start

**Symptoms:** the container exits with code 1 at once.
**Check:** `docker compose logs mb2e`. The log has one line. It names the variable that is missing or wrong, the lock file, or the schema that cannot be migrated.
**Action:** fix the variable in `.env`. For the lock file, stop the second container that uses the volume. For the schema, check `docker compose ps postgres` and `docker compose logs postgres`; a wrong password gives `password authentication failed for user "mb2e"`. The init script runs only on an empty volume, so a changed password file needs `ALTER ROLE mb2e PASSWORD '...'` in `psql`.

### Failure mode 1a — the broker restarts in a loop

**Symptoms:** `docker compose ps` shows `artemis` as `Restarting`; mb2e waits for it.
**Check:** `docker compose logs artemis`. `Initial heap size set to a larger value than the maximum heap size` means that the broker instance was created without `--java-options -Xms64M` (seen on 2026-12-06).
**Action:** fix `EXTRA_ARGS` and remove the volume `artemis-data`; the instance is created again on the next start. Messages in it are lost, and the next deployment sends a new snapshot.

### Failure mode 2 — GitHub shows a delivery error

**Symptoms:** the webhook page shows `401`, `404` or a time-out.
**Check:** `401` means the secret differs. `404` means the path is not `/webhook/github`. A time-out means the reverse proxy does not reach port 8080. The service log has one `step=webhook` line per delivery that reached it: `outcome=refused reason="signature"` confirms a wrong secret; no line at all means the request stopped before the service.
**Action:** correct the secret or the proxy. Redeliver the event from the GitHub webhook page.

### Failure mode 3 — the site does not change after a push

**Symptoms:** the delivery shows `202`, but the target repository has no new commit.
**Check:** `/healthz` shows `lastDeploy.outcome`. `up_to_date` means the built site did not change. `refused` means a safety check stopped the run, for example no note has the tag. `failed` means git failed.
**Action:** read the `step=deploy` lines in the log. For `failed`, check that the token has not expired and has write access to the target.

### Failure mode 4 — an image does not load on the site

**Symptoms:** images are broken only for notes whose images use Git LFS.
**Cause:** the clone holds pointer files. The server mode does not support Git LFS.
**Action:** store the images in the repository without LFS.

### Failure mode 5 — a container was OOM-killed

**Symptoms:** the panel "OOM kills in the last 24 hours" is above 0; a container restarted; the hosting provider reports OOM killer events.
**Check:** `docker inspect <container> --format '{{.State.OOMKilled}} {{.RestartCount}}'`; `cat /sys/fs/cgroup/system.slice/docker-<id>.scope/memory.events` shows `oom_kill`; `memory.peak` in the same folder shows the highest use. The panel "OOM kills per container (24 h)" names the cgroup: `docker/<name>`, `k3s/<namespace>/<pod>`, or `kubepods` for a pod that ended before the next count (every 30 s); for a pod, `kubectl -n <namespace> get pod <pod> -o jsonpath='{.status.containerStatuses[*].lastState.terminated.reason}'` shows `OOMKilled`.
**Action:** raise the `mem_limit` of that service, or lower the runtime limit inside it (`GOMEMLIMIT`, Java heap) to about 80 % of the limit. Do not remove the limit: an unbounded service can take the memory of the whole host.

### Failure mode 6 — the disk fills up

**Symptoms:** a deployment fails with `No space left on device`; the panel "Disk / free" drops.
**Check:** `df -h /`; `docker system df`; `du -sh /var/lib/docker/volumes/* /var/backups/mb2e`.
**Action:** `docker image prune` removes images that no container uses (keep the commit tag of the running image for a rollback). Logs are rotated (`max-size`), Loki and Prometheus keep 30 days, and the dumps 14 days; a full disk usually means old images.

### Failure mode 7 — Grafana does not open

**Symptoms:** `http://localhost:3000` does not answer through the SSH tunnel.
**Check:** the tunnel says `bind: Address already in use` when port 3000 is taken on the workstation; on the host, `docker compose ps` in the observability folder and `ss -lntp | grep 3000` (must show `127.0.0.1:3000`).
**Action:** use another local port (`-L 3001:127.0.0.1:3000`), or start the stack with `docker compose up -d`.

---

## Part 3 — Operations on the VPS

The host runs the services in the k3s namespace `mb2e` (files from `deploy/k8s/`, secrets made from `<deploy-dir>/.env` and `secrets/`) and the observability stack in compose (`<observability-dir>`, files from `deploy/observability/`). `<deploy-dir>` keeps `docker-compose.yml`, `deploy/` and `.env` of the deployed commit: the backup scripts run from it, and compose is the way back. Secrets stay on the host and are never printed.

### Update the service

A merge to `main` deploys by itself (`.github/workflows/deploy.yml`, [ADR 0019](../decisions/0019-deploy-on-merge-over-ssh-with-rollback.md)): tests, the image `ghcr.io/mbero/mb2e:<commit>`, then `mb2e-deploy` on the host. The job log and `journalctl -t mb2e-deploy` show one `step=cd` line per stage: `started`, then `deployed`, or `rolling_back` and `failed`.

- **Roll back by hand:** *Actions → deploy → Run workflow* with the SHA of an earlier commit; its image must still be in GHCR. The host keeps the 3 newest images.
- **Without GitHub:** on the workstation, `git archive --format=tar <commit> | docker buildx build --platform linux/amd64 -t mb2e:<commit> --load -`, then `docker save mb2e:<commit> | gzip -1 | ssh -p <ssh-port> root@<host> 'gunzip | docker load && docker tag mb2e:<commit> mb2e:prod'`, then step 3 below.
- **Start by hand:** `docker compose -f docker-compose.yml -f deploy/docker-compose.mikrus.yml up -d mb2e` in `<deploy-dir>`; check `curl -fsS http://127.0.0.1:8080/healthz`.

#### The deploy entry point

| Part | Where | What |
|---|---|---|
| `mb2e-deploy-gate` | `/usr/local/bin` | Forced command of the deploy key: accepts only `mb2e <commit SHA>` |
| `mb2e-deploy` | `/usr/local/sbin`, mode `700` | The deploy and the rollback; the only sudo command of the user `deploy` |
| User `deploy` | no password, not in group `docker` | `authorized_keys` with `restrict,command=...` |
| Secrets `DEPLOY_SSH_KEY`, `DEPLOY_HOST`, `DEPLOY_PORT`, `DEPLOY_KNOWN_HOSTS` | GitHub environment `production` | Only jobs on `main` read them |

A change in `deploy/cd/` needs `sh deploy/cd/install.sh "<public key line>"` on the host after the merge. `TARGET=k8s` installs the deploy to the k3s cluster instead ([ADR 0022](../decisions/0022-deploy-to-k3s-through-the-same-ssh-gate.md)); a rehearsal runs as root with `MB2E_DEPLOY_NAMESPACE=mb2e-staging MB2E_DEPLOY_OVERLAY=overlays/mb2e-staging`, and `MB2E_DEPLOY_IMAGE_REF` names another image to test the rollback. **Rotate the deploy key:** create a new key pair on the host, run `install.sh` with the new public key, store the private key with `gh secret set DEPLOY_SSH_KEY --env production` straight from the host, then delete it there.

### Production in k3s

| Task | Command (as root on the host) |
|---|---|
| State | `k3s kubectl -n mb2e get pods,pvc`; `k3s kubectl top pod -n mb2e` |
| Stop mb2e, keep the database | `k3s kubectl -n mb2e scale deployment/mb2e --replicas=0` (the site answers `502`) |
| Start mb2e | `k3s kubectl -n mb2e scale deployment/mb2e --replicas=1`; ready in about 60–90 s |
| Restart | `k3s kubectl -n mb2e rollout restart deployment/mb2e` |
| Deploy one commit by hand | *Actions → deploy → Run workflow* with its SHA; on the host: `sudo /usr/local/sbin/mb2e-deploy <sha> < <tar of docker-compose.yml and deploy/ of that commit>` |
| Roll back the last deploy | `k3s kubectl -n mb2e rollout undo deployment/mb2e`; the next merge sets the image again |
| Restore the database | `k3s kubectl -n mb2e exec -i postgres-0 -- pg_restore -U postgres -d apps --clean --if-exists < /var/backups/mb2e/<file>.dump`, then the restart above; then `KUBE_NAMESPACE=mb2e sh <observability-dir>/create-grafana-role.sh` |
| Change a secret | `k3s kubectl -n mb2e create secret generic mb2e-env --from-env-file=<deploy-dir>/.env --dry-run=client -o yaml \| k3s kubectl apply -f -`, then the restart above |
| Shell in a pod | `k3s kubectl -n mb2e exec -it deploy/mb2e -- sh` (or Freelens through the SSH tunnel to the API) |

**Back to compose** (k3s fails and cannot be fixed soon; about 3 minutes without the site):

1. `k3s kubectl -n mb2e scale deployment/mb2e --replicas=0`, then `KUBE_NAMESPACE=mb2e sh deploy/backup/backup-database.sh` in `<deploy-dir>` (skip it if PostgreSQL in k3s is gone: use the newest dump).
2. `docker compose -f docker-compose.yml -f deploy/docker-compose.mikrus.yml start postgres artemis`, then `docker exec -i mb2e-postgres-1 pg_restore -U postgres -d apps --clean --if-exists < <dump>` and `sh <observability-dir>/create-grafana-role.sh`.
3. `docker compose -f docker-compose.yml -f deploy/docker-compose.mikrus.yml start mb2e`; wait for `curl -fsS http://127.0.0.1:8080/healthz`.
4. `rm /etc/systemd/system/caddy.service.d/mb2e-upstream.conf && systemctl daemon-reload && systemctl restart caddy`: Caddy falls back to `127.0.0.1:8080`.
5. `TARGET=compose sh deploy/cd/install.sh "<public key line of the deploy key>"`; remove the line `KUBE_NAMESPACE=mb2e` from `/etc/cron.d/mb2e-backup`.
6. In `<observability-dir>`: Alloy scrapes `mb2e:8081` and Grafana reads `postgres:5432` again (the files of the commit before the switch, `git show 6caeb2b:deploy/observability/...`), then `docker compose up -d alloy grafana`.

### Failure mode 8 — the deploy job fails

**Symptoms:** the job `deploy` is red; GitHub sends an e-mail.
**Check:** the job log names the stage. `cannot be pulled`: the package is not public or the image job failed. `backup failed`: PostgreSQL is down (failure mode 1). `rolling_back` then `failed`: the new version did not become healthy and the previous one runs again; read `k3s kubectl -n mb2e logs deploy/mb2e --previous` for the start error. `another deploy is running`: two deploys at once; run the job again. A connection error: the host, its SSH port or the panel firewall. `running version ..., expected ...` after `deployed`: the proxy serves another container; check `docker ps` and the Caddy upstream.
**Action:** fix the cause in a new pull request; the merge deploys again.

### Failure mode 9 — the uptime job fails

**Symptoms:** the job `uptime` is red; GitHub sends an e-mail. Grafana may send nothing, because it runs on the same host.
**Check:** the job log names the answer. `Could not resolve host` or a connection time-out: the host, its network or the DNS; open the hosting panel. A TLS error or a `5xx` page of the provider: the Mikrus proxy, which ends HTTPS, does not reach the VPS; check `systemctl status caddy` on the host. `502` from Caddy: Caddy runs and mb2e does not (failure mode 1). A valid answer without `up`: read `curl -fsS http://127.0.0.1:8080/healthz` on the host.
**Action:** fix the cause; the next scheduled run, or *Run workflow*, turns the job green. A single red run between green ones is usually a short network fault on the GitHub side.

### Change a compose or deploy file

The deploy installs `docker-compose.yml` and `deploy/` of the deployed commit. For a change outside a deploy, copy only committed files, so the host never runs a file that is not in `main`:
`git archive --format=tar HEAD docker-compose.yml deploy | ssh -p <ssh-port> root@<host> 'cd <deploy-dir> && tar -xf -'`, then `up -d`. `up -d` recreates only the containers whose configuration changed; a new limit on PostgreSQL or the broker restarts it for a few seconds. For the observability folder, copy from macOS with `COPYFILE_DISABLE=1 tar --no-xattrs`: Grafana refuses the `._*` files that macOS `tar` adds.

### Backup and restore

| What | How | When | Where |
|---|---|---|---|
| Database `apps` (schemas `mb2e`, `mbve`) | `deploy/backup/backup-database.sh`: `pg_dump -Fc`, checked for the `PGDMP` header | 03:30 every night (`deploy/backup/mb2e-backup.cron` in `/etc/cron.d`) | `/var/backups/mb2e`, mode `700`, 14 days; a copy on the provider backup space with `rsnappush` when its key exists |
| Restore test | `deploy/backup/restore-test.sh`: the newest dump into a throw-away container without network; compares the number of deployments | 04:15 every Sunday | — |
| Secrets, `.env` | not backed up: a lost secret is rotated and generated again | — | — |
| Workspace, Grafana, Loki, Prometheus volumes | not backed up: the clones come back from GitHub, the dashboards from the repository, the metrics are disposable | — | — |

Results: `journalctl -t mb2e-backup`. Restore into production after a data loss:
`docker exec -i mb2e-postgres-1 pg_restore -U postgres -d apps --clean --if-exists < /var/backups/mb2e/<file>.dump`, then restart mb2e. With the database in k3s: `KUBE_NAMESPACE=mb2e` for both backup scripts (also in the cron file), and `kubectl -n mb2e exec -i postgres-0 -- pg_restore -U postgres -d apps --clean --if-exists < <file>.dump`, then `kubectl -n mb2e rollout restart deployment/mb2e`.

### Host checks once a week

```bash
df -h / && docker system df                      # disk
journalctl -t mb2e-backup --since -8d | tail      # last dumps and the Sunday restore test
docker ps --format '{{.Names}} {{.Status}}'       # every observability container up and healthy
k3s kubectl get pods -A                           # every pod Running, few restarts
apt list --upgradable 2>/dev/null | wc -l          # host packages to update
```
Update the host packages with `apt-get upgrade`; a reboot is safe: every container and Caddy come back without a login in about 40 s.

