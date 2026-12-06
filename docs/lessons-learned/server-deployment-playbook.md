---
title: Server mode deployment — landscape and diagnostic playbooks
type: lesson
status: draft
updated: 2026-12-06
sources:
  - docker-compose.yml
  - .env.example
  - src/main/java/io/github/mbero/mb2e/ServerLauncher.java
tags: [server-mode, docker, operations]
---

# Server mode deployment — landscape and diagnostic playbooks

> Status `draft`: the cases below come from local tests and a local container, not from a production incident.

## Part 1 — Current state

### What this component does

The container runs `mb2e serve`. It receives a GitHub push webhook and pushes the built site to the target repository.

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
| `secrets/` | mode `700`; the files keep the default mode | host folder | Compose mounts each file as it is; a file with mode `600` owned by root cannot be read by the container users |

---

## Part 2 — Diagnostic playbooks

### Shared toolkit

```bash
docker compose ps
docker compose logs --tail 100 mb2e
curl -fsS http://127.0.0.1:8080/healthz
```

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
