---
title: Observability — how logs, metrics and the history reach Grafana
type: knowledge
status: current
updated: 2026-12-06
sources:
  - deploy/observability/docker-compose.yml
  - deploy/observability/config.alloy
  - deploy/observability/loki.yaml
  - deploy/observability/prometheus.yml
  - deploy/observability/grafana/provisioning/datasources/datasources.yaml
  - deploy/observability/create-grafana-role.sh
tags: [deploy, observability]
---

# Observability — how logs, metrics and the history reach Grafana

## Summary

- Alloy sends the container logs to Loki and the host and container metrics to Prometheus; both keep 30 days.
- Grafana reads Loki, Prometheus and the table `mb2e.deployments` through a read-only role.
- Grafana listens on the loopback of the host; open it through an SSH tunnel.

---

## Q: How do I start it and open it?

**Date:** 2026-12-06
**Answered from:** running system

### Answer

On the host, after the mb2e compose runs:

```sh
cd deploy/observability
install -d -m 700 secrets
for f in grafana_admin_password grafana_db_password; do
  (umask 022; openssl rand -hex 24 | tr -d '\n' > secrets/$f)
done
sh create-grafana-role.sh          # once; again after a new password
docker compose up -d
```

On the workstation: `ssh -L 3000:127.0.0.1:3000 -p <ssh-port> root@<host>`, then `http://localhost:3000`, user `admin`, the password from `secrets/grafana_admin_password`. The dashboards are in the folder **mb2e**.

Copy the folder from macOS with `COPYFILE_DISABLE=1 tar --no-xattrs`; Grafana refuses the `._*` files that macOS `tar` adds.

### Data flow

| Source | Collector | Store | Labels or tables |
|---|---|---|---|
| Container logs (Docker API) | Alloy `loki.source.docker` | Loki | `project`, `service`, `container`; for mb2e also `level`, `step`, `outcome` |
| Host (`/proc`, `/sys`) | Alloy `prometheus.exporter.unix` | Prometheus | `node_*`, `instance="mikrus"` |
| Containers (cgroups, containerd) | Alloy `prometheus.exporter.cadvisor` | Prometheus | `container_*` with `name`, `project`, `service` |
| Deployment history | Grafana | PostgreSQL | `mb2e.deployments`, role `grafana` |

### Dashboards

| Dashboard | Shows |
|---|---|
| mb2e service | Last deployment, deployments by outcome per day, history table, webhook deliveries, video hand-over, warnings and errors, step lines |
| Mikrus host | Host memory, disk and CPU; memory and CPU of each container and memory against its limit; container starts; OOM kills per container in the last 24 hours |

### Configuration that matters

| Key | Value | Why it matters |
|---|---|---|
| Grafana `ports` | `127.0.0.1:3000:3000` | No public port |
| Loki `retention_period`, Prometheus `--storage.tsdb.retention.time` | `720h`, `30d` | Disk use stays bounded |
| `mem_limit` | Grafana 512m, Loki 384m, Prometheus 256m, Alloy none | Grafana 13 was OOM-killed under 256 MiB; Loki peaked at 252 of 256 MiB; see the LXC note below for Alloy |
| `GOMEMLIMIT` | Grafana 400MiB, Loki 300MiB, Prometheus 200MiB, Alloy 200MiB | About 80 % of the limit: the Go garbage collector works harder before the kernel OOM killer stops the container |
| `GF_PLUGINS_DISABLE_PLUGINS` | every bundled data source except Loki, Prometheus, PostgreSQL | Each bundled data source runs as its own process of 25–40 MiB; 14 processes became 3 |
| Alloy `GOMEMLIMIT` | `200MiB` | Keeps the Go heap small without a container limit |
| Alloy `cgroup: host`, containerd socket, `/sys/fs/cgroup` | mounted read-only | cAdvisor finds the containers only with them |
| Role `grafana` | `SELECT` on `mb2e.deployments`, `default_transaction_read_only` | A `DELETE` fails with `read-only transaction` |

### Memory rule

Every container has a `mem_limit`, and every runtime inside it has its own lower limit: `GOMEMLIMIT` for Go, the heap for Java (`-XX:MaxRAMPercentage=75` in mb2e, `--java-memory 256M` in Artemis). The kernel OOM killer stops a container that reaches its limit, without a graceful shutdown, and the hosting provider counts each kill on the host. The panel "OOM kills in the last 24 hours" must stay at 0. A value above 0 means: raise that limit, or lower the runtime limit inside it.

### LXC notes (Mikrus)

- `/proc/meminfo` in a container shows the memory limit of that container. With a limit on Alloy the host panels showed 256 MiB, so Alloy has none.
- `node_cpu_seconds_total` counts the CPUs of the physical host. The CPU panel uses the root cgroup: `rate(container_cpu_usage_seconds_total{id="/"}[...])`, where `1.0` is the one vCPU.
- The Loki image has no shell and no HTTP client, so Loki has no health check. Alloy and Grafana retry until it answers.

### Evidence

- Test on the server, 2026-12-06: all 20 panels returned data; host memory about 1.1 of 4 GB with the stack.
- `deploy/observability/docker-compose.yml`, `deploy/observability/config.alloy`.
