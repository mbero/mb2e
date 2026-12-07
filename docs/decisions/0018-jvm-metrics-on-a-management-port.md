---
title: Publish the JVM, HTTP and deployment metrics of mb2e on a management port
type: decision
status: current
updated: 2026-12-06
sources:
  - src/main/java/io/github/mbero/mb2e/Mb2eEnvironment.java
  - src/main/java/io/github/mbero/mb2e/ServerEnvironment.java
  - src/main/java/io/github/mbero/mb2e/adapter/in/web/MicrometerDeployMetrics.java
  - deploy/observability/config.alloy
tags: [observability, server-mode]
---

# 0018 — Publish the JVM, HTTP and deployment metrics of mb2e on a management port

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-06 |
| Deciders | Project owner |
| Supersedes | the row "Actuator and Micrometer in mb2e" of ADR 0017 |
| Superseded by | none |

## Context

ADR 0017 left Actuator out: the step lines and cAdvisor showed deployments and container memory. They do not show the heap, the garbage collector, the threads, the HTTP latency or the time of one deployment run. The owner wants the classic JVM panels of a Spring Boot service, and the metrics must not be reachable from the internet.

## Decision

The server mode adds Spring Boot Actuator and the Micrometer Prometheus registry. Only `health` and `prometheus` are exposed, and only on `management.server.port`, which comes from `MB2E_MANAGEMENT_PORT`. Without the variable there is no metrics port. Compose sets `8081` and does not publish it; Caddy forwards only the main port. Grafana Alloy joins the network `mb2e` and scrapes `mb2e:8081/actuator/prometheus` every 30 s. `DeployQueue` reports each run as timers `mb2e.deploy.run`, `mb2e.deploy.wait` and `mb2e.deploy.latency` (tag `outcome`, fixed buckets) and the gauge `mb2e.deploy.queue.state`. HTTP requests get fixed buckets from 50 ms to 5 s instead of a full histogram.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Metrics on the main port behind the dashboard login | Alloy would need a session; one mistake in the security rules would publish them |
| JMX exporter as a Java agent | One more artefact in the image; no HTTP or deployment metrics |
| Full percentile histograms | Many more series on a small Prometheus; fixed buckets answer p95 well enough |
| Keep only cAdvisor | No view inside the JVM |

## Consequences

**Positive:**

- Heap, GC, threads, HTTP latency and the deployment time are visible and can feed alerts.
- The metrics port answers only on the Docker network; a test proves that the main port answers `404` for `/actuator/*`.

**Negative — the cost we accept:**

- A larger image and a few MiB of heap for the registry.
- Alloy, which already mounts the Docker socket, can now also reach the other services on the network `mb2e`.
- mb2e uses `PGSimpleDataSource` without a pool, so there are no connection pool metrics.

## Revisit when

mbve gets the same metrics, or a second host needs to scrape them.
