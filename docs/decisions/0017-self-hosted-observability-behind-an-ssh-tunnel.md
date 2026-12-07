---
title: Self-host Grafana, Loki and Prometheus beside the services, reached through an SSH tunnel
type: decision
status: current
updated: 2026-12-06
sources:
  - deploy/observability/docker-compose.yml
  - deploy/observability/config.alloy
  - deploy/observability/create-grafana-role.sh
tags: [deploy, observability]
---

# 0017 — Self-host Grafana, Loki and Prometheus beside the services, reached through an SSH tunnel

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-06 |
| Deciders | Project owner |
| Supersedes | none |
| Superseded by | in part by [0018](0018-jvm-metrics-on-a-management-port.md) (JVM metrics) |

## Context

mb2e runs on one small VPS (4 GB, 1 vCPU, unprivileged LXC). Its logs live in rotated container logs, its history in PostgreSQL, and the host memory is shared by every container. The owner wants one place to see the last deployment, the webhook deliveries, the errors and the memory, without a new public port and without a paid service.

## Decision

A separate Compose project in `deploy/observability/` runs Grafana Alloy, Loki, Prometheus and Grafana on the same host. Alloy reads the container logs and the host and container metrics. Loki and Prometheus keep 30 days. Grafana listens on `127.0.0.1:3000` only and is opened through an SSH tunnel. It reads the deployment history through a PostgreSQL role that may only `SELECT` on `mb2e.deployments`. Data sources and dashboards are files in the repository. Alerts are a separate decision.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Grafana Cloud free tier | Logs and history leave the host; limits and an account to manage |
| Public Grafana behind Caddy and a login | A public admin interface on a small VPS; the tunnel is enough for one person |
| Actuator and Micrometer in mb2e | Changes the service; the step lines and cAdvisor already give what the dashboards need |
| No observability | Memory and errors stay invisible until something stops |

## Consequences

**Positive:**

- No public port and no third party; the stack stops with one `docker compose down`.
- The dashboards and data sources are reviewed like code.
- mb2e needs no change: Alloy reads its logfmt step lines.

**Negative — the cost we accept:**

- About 700 MiB of the 4 GB host.
- Alloy mounts the Docker socket, which is root-equivalent.
- In LXC, Alloy must run without a memory limit, or the host panels show its limit (see the playbook).

## Revisit when

A second person needs access, alerts need a public check, or the host runs short of memory.
