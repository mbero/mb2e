---
title: Observability — how logs, metrics and the history reach Grafana
type: knowledge
status: current
updated: 2026-12-15
sources:
  - deploy/observability/docker-compose.yml
  - deploy/observability/config.alloy
  - deploy/observability/loki.yaml
  - deploy/observability/prometheus.yml
  - deploy/observability/grafana/provisioning/datasources/datasources.yaml
  - deploy/observability/create-grafana-role.sh
  - deploy/observability/grafana/provisioning/alerting/rules.yaml
  - deploy/observability/grafana/provisioning/alerting/contact-points.yaml
  - deploy/observability/grafana/dashboards/mb2e-jvm.json
  - src/main/java/io/github/mbero/mb2e/adapter/in/web/MicrometerDeployMetrics.java
  - .github/workflows/uptime.yml
  - deploy/k8s/monitoring/alloy-reader.yaml
  - deploy/observability/oom-counter/oom-kills.sh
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
| mb2e JVM, HTTP, deployments (`/actuator/prometheus` on the NodePort `k3s-node:30081`) | Alloy `prometheus.scrape "mb2e"`, every 30 s | Prometheus | `jvm_*`, `http_server_requests_*`, `tomcat_*`, `mb2e_deploy_*`; `job="mb2e"`, `application="mb2e"` |
| Deployment history | Grafana | PostgreSQL | `mb2e.deployments`, role `grafana` |

### Dashboards

| Dashboard | Shows |
|---|---|
| mb2e service | Last deployment, deployments by outcome per day, history table, webhook deliveries, video hand-over, warnings and errors, step lines |
| Mikrus host | Sections: **Overview** (memory, CPU, disk, containers, 24 h availability, OOM kills); **Memory** (host breakdown into processes, page cache and free; working set and page cache per container; usage against the limit; sum of limits against the host); **Pressure** (PSI: time waiting for memory and CPU, host and per container); **CPU** (by mode including `steal`, load average against the vCPU count, per container); **Disk** (free space with a 7-day forecast, reads and writes per container, Prometheus data size); **Network** (host and per container, established TCP connections); **Availability** (`/healthz` response time, status, 7-day availability); **Containers** (starts, OOM kills) |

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
| mb2e `MB2E_MANAGEMENT_PORT` | `8081`, not published | Only `health` and `prometheus` answer, and only on this port; the main port answers `404` for `/actuator/*` ([ADR 0018](../decisions/0018-jvm-metrics-on-a-management-port.md)) |
| Alloy `networks` | `default`, `mb2e` | Alloy reaches the metrics port by the service name |
| Role `grafana` | `SELECT` on `mb2e.deployments`, `default_transaction_read_only` | A `DELETE` fails with `read-only transaction` |

### Read the logs

In Grafana, the dashboard "mb2e service" has the panels "Step lines" and "Warnings and errors". For other questions, open *Explore*, choose **Loki** and type a query in *Code* mode:

| To see | Query |
|---|---|
| All lines of mb2e | `{service="mb2e"}` |
| Deployments | `{service="mb2e", step="deploy"}` |
| Failed deployments | `{service="mb2e", step="deploy", outcome="failed"}` |
| Webhook deliveries | `{service="mb2e", step="webhook"}` |
| Dashboard sign-ins | `{service="mb2e", step="login"}` |
| Errors of mb2e | `{service="mb2e", level="ERROR"}` |
| PostgreSQL, the broker | `{service="postgres"}`, `{service="artemis"}` |
| The observability stack | `{project="observability"}` |
| One run, by its trace id | `{service="mb2e"} \|= "traceId=<id>"` |

Without Grafana, on the host:

| To see | Command |
|---|---|
| mb2e, live | `docker logs -f --tail 100 mb2e-mb2e-1` |
| Step lines only | `docker logs mb2e-mb2e-1 2>&1 \| grep mb2e.step` |
| The step log in the volume (survives a new image) | `docker exec mb2e-mb2e-1 tail -n 100 /var/lib/mb2e/logs/steps.log` |
| Caddy | `journalctl -u caddy --since today` |
| Backups and restore tests | `journalctl -t mb2e-backup --since -8d` |
| The observability stack | `docker compose logs --tail 50 <service>` in its folder |

Kept: container logs 5 × 10 MB per service, Loki 30 days, the step log without a limit (a few hundred bytes per step).

### Alerts by e-mail

Grafana evaluates the rules in `grafana/provisioning/alerting/rules.yaml` every minute and sends e-mail through the SMTP server of a separate Gmail account (`smtp.gmail.com:587`, STARTTLS). Gmail accepts about 500 recipients a day, far more than the alerts need. Critical alerts go out at once and again every hour while they last; warnings are grouped into one e-mail at most every 4 hours. Each alert also sends a resolved e-mail.

| Severity | Rule | Condition |
|---|---|---|
| critical | Deployment failed | a `step=deploy outcome=failed` line in the last 5 minutes |
| critical | Service does not answer | the public `/healthz` (Alloy blackbox probe) fails for 2 minutes, or the probe has no data |
| critical | Container OOM-killed | any `vps_oom_kills_total{cgroup="/"}` increase in 10 minutes, or no such series |
| critical | Disk almost full | more than 90 % of `/` for 5 minutes |
| warning | Host memory high | more than 85 % for 10 minutes |
| warning | CPU busy | more than 90 % of the vCPU for 15 minutes |
| warning | Container restarts | 3 or more starts of one container in an hour |
| warning | OOM counter stale | the file of the OOM counter is older than 5 minutes for 5 minutes |
| warning | Disk filling up | more than 80 % of `/` for 15 minutes |
| warning | mb2e heap full after GC | the old generation of mb2e more than 85 % used after a full collection for 15 minutes |
| warning | mb2e spends its time in GC | GC overhead of mb2e above 10 % for 15 minutes |
| warning | mb2e answers with server errors | more than 5 % of the HTTP answers are 5xx for 10 minutes |

Set-up on the host, once:

1. In the Google account, turn on 2-Step Verification and create an app password. The app password opens the whole mailbox, so it lives only in the secret file.
2. `cp alerting.env.example alerting.env && chmod 600 alerting.env`, then fill in `GF_SMTP_HOST`, the SMTP login, the sender (the same address as the login) and `ALERT_EMAIL_TO`. The file stays on the host (`.gitignore`).
3. Write the app password into `secrets/grafana_smtp_password` without a new line: `read -rs k && printf %s "$k" > secrets/grafana_smtp_password`.
4. `docker compose up -d grafana`, then send a test from *Alerting → Contact points → owner e-mail → Test*.

Without `alerting.env` the rules still run and show in Grafana, and no e-mail goes out. The probe cannot report a down host: an external uptime check covers that case.

### External uptime check

The probe cannot report a down host, so `.github/workflows/uptime.yml` checks `https://mb2e.byst.re/healthz` from GitHub every 15 minutes. A run fails when 3 attempts in about 2 minutes give no `"status":"up"`. GitHub then sends an e-mail to the person who last changed the schedule; check that *Settings → Notifications → Actions* sends e-mail for failed workflows.

- GitHub may start a scheduled run 5–15 minutes late, so the check finds an outage within about 30 minutes. Grafana stays the first alert while the host runs.
- GitHub pauses the schedule after 60 days without activity in the repository; *Actions → uptime → Enable workflow* starts it again.
- *Run workflow* with a `url` checks another address, for example a wrong one to test the failure e-mail.

### Pods of the k3s cluster

Alloy runs in compose, outside the cluster, so a failure of k3s stays visible (ADR 0020). It reads the pods in two ways:

- **Logs:** the kubelet files `/var/log/pods/<namespace>_<pod>_<uid>/<container>/0.log`, mounted read-only. `stage.cri` removes the kubelet prefix. The label `service` is the container name in namespace `mb2e` (the same as in compose, so the dashboards and the step labels keep working), `<container>-staging` in `mb2e-staging`, and `<namespace>/<container>` elsewhere. Every pod line has `project="k3s"`.
- **Memory, CPU, OOM kills:** `https://<node-address>:10250/metrics/cadvisor` of the kubelet, with the token of the service account `alloy` (`deploy/k8s/monitoring/`, only `get` on `nodes/metrics`). Only container series stay, with `name="<namespace>/<container>"`; the panels and the OOM alert that group by `name` show them beside the compose containers.

Set-up on the host, once, before `docker compose up -d` of the observability stack (compose refuses to start without the three secret files):

```sh
kubectl apply -k deploy/k8s/monitoring
cd deploy/observability && umask 077
kubectl -n monitoring get secret alloy-token -o jsonpath='{.data.token}' | base64 -d > secrets/k8s_token
cp /var/lib/rancher/k3s/agent/server-ca.crt secrets/k8s_ca
printf '%s\n' '<private address of the node>' > secrets/k8s_node_address
```

Alloy reads the JVM metrics of mb2e from the NodePort 30081, and Grafana reads the deployment history from the NodePort 30432. Both reach the node as `k3s-node`: the compose file adds it to `/etc/hosts` from `K3S_NODE_IP` in the file `.env` beside it. Caddy reaches mb2e on the NodePort 30080 through `MB2E_UPSTREAM` in a systemd drop-in of `caddy.service`.

### Memory rule

Every container has a `mem_limit`, and every runtime inside it has its own lower limit: `GOMEMLIMIT` for Go, the heap for Java (`-XX:MaxRAMPercentage=75` in mb2e, `--java-memory 256M` in Artemis). The kernel OOM killer stops a container that reaches its limit, without a graceful shutdown, and the hosting provider counts each kill on the host. The panel "OOM kills in the last 24 hours" must stay at 0. A value above 0 means: raise that limit, or lower the runtime limit inside it.

### LXC notes (Mikrus)

- `/proc/meminfo` in a container shows the memory limit of that container. With a limit on Alloy the host panels showed 256 MiB, so Alloy has none.
- With `cgroup: host` on Alloy, `node_cpu_seconds_total` and `node_load*` show the one vCPU of the VPS (without it they showed the 8 CPUs of the physical host). The root cgroup `container_cpu_usage_seconds_total{id="/"}` gives the same busy share.
- `node_boot_time_seconds` is the start of the physical host, not of the VPS: the dashboard has no uptime panel.
- Pressure (PSI) of the VPS is `container_pressure_*{id="/"}`.
- The Loki image has no shell and no HTTP client, so Loki has no health check. Alloy and Grafana retry until it answers.
- cAdvisor counts OOM kills from the kernel log (`/dev/kmsg`), which the LXC container lacks, so `container_oom_events_total` stays 0. The timer `mb2e-oom-counter` (`deploy/observability/oom-counter/`) writes `vps_oom_kills_total` every 30 s from `memory.events` of the cgroup root (`cgroup="/"`), `kubepods`, each Docker container (`docker/<name>`) and each pod (`k3s/<namespace>/<pod>`); the `textfile` collector of Alloy reads it. Install: `sh deploy/observability/oom-counter/install.sh` as root. `/proc/vmstat` counts the whole physical host.

### Evidence

- Test on the server, 2026-12-06: all 20 panels returned data; host memory about 1.1 of 4 GB with the stack.
- `deploy/observability/docker-compose.yml`, `deploy/observability/config.alloy`.
