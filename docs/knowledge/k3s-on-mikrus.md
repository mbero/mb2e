---
title: How production runs in the single-node k3s cluster on the Mikrus VPS
type: knowledge
status: current
updated: 2026-12-11
sources:
  - deploy/k8s/base/mb2e.yaml
  - deploy/k8s/overlays/mb2e/kustomization.yaml
  - deploy/k8s/overlays/mb2e/node-ports.yaml
  - deploy/k8s/overlays/mb2e/grafana-to-postgres.yaml
  - deploy/cd/mb2e-deploy-k8s.sh
  - deploy/Caddyfile.mikrus
  - deploy/observability/docker-compose.yml
  - deploy/backup/mb2e-backup.cron
tags: [deployment, kubernetes, mikrus]
---

# How production runs in the single-node k3s cluster on the Mikrus VPS

Since 2026-12-11, mb2e, PostgreSQL and Artemis run as pods in the namespace `mb2e` of a k3s cluster on the VPS ([ADR 0020](../decisions/0020-application-stack-on-single-node-k3s.md)). Caddy and the observability stack stay outside the cluster, so they can report a failure of it.

## The way of a request

```text
Mikrus proxy (HTTPS) → Caddy :80 on the host → <private-ip>:30080 (NodePort mb2e-public) → pod mb2e :8080
Alloy (compose)   → k3s-node:30081 (NodePort mb2e-metrics)   → pod mb2e :8081 /actuator/prometheus
Grafana (compose) → k3s-node:30432 (NodePort postgres-grafana) → postgres-0 :5432, role "grafana"
mb2e pod          → Service postgres :5432, Service artemis :61616
```

| Part | Where it is set | Why |
|---|---|---|
| NodePorts only on the private address | k3s config: kube-proxy `nodeport-addresses` | `127.0.0.1` and the public IPv6 address refuse the ports; nothing of the cluster is open to the internet |
| Caddy upstream | `MB2E_UPSTREAM` in `/etc/systemd/system/caddy.service.d/mb2e-upstream.conf`; `deploy/Caddyfile.mikrus` falls back to `127.0.0.1:8080` | One Caddyfile for compose and k3s; the address stays out of git |
| `k3s-node` in Alloy and Grafana | `extra_hosts` in `deploy/observability/docker-compose.yml`, `K3S_NODE_IP` in `.env` beside it | Same reason |
| Network policy for Grafana | `deploy/k8s/overlays/mb2e/grafana-to-postgres.yaml` | kube-router checks a container packet before kube-proxy rewrites its source to `10.42.0.1`; Grafana leaves through the Docker network `mb2e` (its default route), so both Docker networks are allowed |
| `enableServiceLinks: false` | `deploy/k8s/base/mb2e.yaml` | A Service named `mb2e` would add `MB2E_PORT` and `MB2E_SERVICE_HOST`, which the service reads as settings |
| Strategy `Recreate` | `deploy/k8s/base/mb2e.yaml` | One workspace volume, one writer; each deploy has a gap of about 45–90 s |

## Memory

- The k3s unit has `MemoryMax=1G` (systemd drop-in); the kubelet reserves `system-reserved=memory=2304Mi`, so all pods share 1792 MiB.
- Production requests 704 MiB (mb2e 384, Artemis 256, PostgreSQL 64); its limits add up to 1536 MiB. The rehearsal namespace `mb2e-staging` has the same size, so it runs only while production is quiet; it was scaled to 0 at the switch.
- OOM kills: the timer `mb2e-oom-counter` counts them from `memory.events` of every cgroup, pods included (see [`observability.md`](observability.md)).

## Unprivileged LXC

k3s needs three changes to start in the container: `/dev/kmsg` links to `/dev/console` (tmpfiles), the feature gate `KubeletInUserNamespace=true` for the kubelet, the API server and the controller manager, and kube-proxy `conntrack-max-per-core=0`. Traefik and ServiceLB are off, because Caddy owns ports 80 and 443. The API server advertises the private address; a loopback advertise address stops it.

## Deploy, backup, watch

- A merge to `main` deploys through the forced SSH command into `deploy/cd/mb2e-deploy-k8s.sh` ([ADR 0022](../decisions/0022-deploy-to-k3s-through-the-same-ssh-gate.md)). The first deploy after the switch took 45 s.
- The nightly dump and the Sunday restore test read `postgres-0` through `kubectl exec`: `KUBE_NAMESPACE=mb2e` in `/etc/cron.d/mb2e-backup`.
- Alloy reads the pod logs from `/var/log/pods` and the pod memory from the kubelet cAdvisor; the dashboards show pods as `<namespace>/<container>`.
- The operations (start, stop, roll back, restore, back to compose) are in the [playbook](../lessons-learned/server-deployment-playbook.md#production-in-k3s).

## Gaps

- The compose containers of mb2e, PostgreSQL and Artemis stay stopped on the host with their volumes until the watch of #55 ends; after it they go, and the volumes stay 14 days more.
- mbve does not run on the host; if it comes back, it reaches the broker through the cluster, not through the Docker network `mb2e` of [ADR 0016](../decisions/0016-shared-services-in-the-mb2e-compose.md).
