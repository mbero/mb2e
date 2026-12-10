---
title: Run mb2e, PostgreSQL and Artemis on a single-node k3s cluster; the monitoring stays in compose
type: decision
status: current
updated: 2026-12-10
sources:
  - docker-compose.yml
  - deploy/docker-compose.mikrus.yml
  - deploy/observability/docker-compose.yml
tags: [deployment, kubernetes]
---

# 0020 — Run mb2e, PostgreSQL and Artemis on a single-node k3s cluster; the monitoring stays in compose

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-10 |
| Deciders | Project owner (2026-12-10) |
| Supersedes | 0016, from the cutover on |
| Superseded by | none |

## Context

The server is an unprivileged LXC container with 4 GB of memory and one vCPU. mb2e, PostgreSQL and Artemis run in the mb2e compose file (ADR 0016); Grafana, Loki, Prometheus and Alloy run in a second compose file (ADR 0017). The owner wants to learn Kubernetes on the real service, not only on demo pods. A single-node k3s cluster already runs beside the compose stacks, with three workarounds for the container: a `/dev/kmsg` link, the kubelet feature `KubeletInUserNamespace`, and kube-proxy without conntrack changes.

## Decision

mb2e, PostgreSQL and Artemis move together into the namespace `mb2e` of the k3s cluster. PostgreSQL and Artemis run as `StatefulSet` with a `local-path` volume; mb2e runs as a `Deployment` with one replica, the strategy `Recreate` and the same memory limits as in compose. The secrets are made on the server and never enter git. Caddy stays on the host and forwards to a `NodePort` of mb2e; kube-proxy accepts `NodePort` traffic only on the private address of the container. Grafana, Loki, Prometheus and Alloy stay in compose and reach the metrics port and the database role through the same kind of `NodePort`. Practice pods run in the namespace `lab` under a `ResourceQuota` of 192 MiB. The compose services of mb2e stay on the server, stopped, for seven days after the cutover; ADR 0016 is superseded from the cutover on.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Stay on Docker Compose | Works well, but teaches nothing about Kubernetes, which is the goal of the owner |
| Only mb2e in k3s, PostgreSQL and Artemis in compose | The pods would need two more paths into the compose network; the stateful part is what the owner wants to practise |
| Grafana, Loki, Prometheus and Alloy in k3s as well | A failure of k3s would take the service and the tool that explains the failure; Alloy needs host paths and wider rights in the LXC container (owner, 2026-12-10) |
| kind or k3d on the server | Both run Kubernetes nodes as privileged Docker containers; the LXC container adds a second layer of workarounds |
| A second VPS for Kubernetes | Costs money and leaves the real service on compose |
| Traefik and ServiceLB of k3s | Both take the ports 80 and 443, which Caddy already serves |

## Consequences

**Positive:**

- The real service teaches volumes, secrets, probes, rollouts and rollbacks.
- The monitoring sees a failure of k3s, because it runs outside the cluster.
- The way back is short: the stopped compose services and their volumes stay on the server for seven days.

**Negative — the cost we accept:**

- One node in an LXC container: an upgrade of k3s can break a workaround, so the k3s version stays pinned and an upgrade goes through the lab first.
- The k3s control plane takes up to 1 GiB, memory that compose did not need.
- The deploy over SSH (ADR 0019) must change from compose to `kubectl`; that change gets its own ADR.
- mbve joins the cluster as well, or reaches PostgreSQL and Artemis through a `NodePort`.

## Revisit when

The service runs seven days without a problem (then decide on the monitoring in k3s), the server gets more memory or a second node, or a k3s upgrade fails in the lab.
