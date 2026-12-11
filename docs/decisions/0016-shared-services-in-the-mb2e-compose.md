---
title: Run PostgreSQL and the Artemis broker in the mb2e compose file; mbve joins its network
type: decision
status: superseded
updated: 2026-12-11
sources:
  - docker-compose.yml
  - deploy/postgres/init-roles.sh
tags: [deployment, messaging, persistence]
---

# 0016 — Run PostgreSQL and the Artemis broker in the mb2e compose file; mbve joins its network

| Field | Value |
|---|---|
| Status | superseded |
| Date | 2026-12-06 |
| Deciders | Project owner (2026-12-06) |
| Supersedes | none |
| Superseded by | [0020](0020-application-stack-on-single-node-k3s.md), since the switch of 2026-12-11 |


> **Superseded on 2026-12-11** by [ADR 0020](0020-application-stack-on-single-node-k3s.md): mb2e, PostgreSQL and Artemis run in the k3s namespace `mb2e`. The compose file stays for a local run and as the way back on the server.
## Context

mb2e and mbve share one PostgreSQL instance (ADR 0015) and one ActiveMQ Artemis broker (ADR 0014) on a host with 4 GB of memory. Each repository has its own compose file. The shared services must live in exactly one of them, or in a third one.

## Decision

The compose file of mb2e runs PostgreSQL 18 and Artemis 2.40 (`apache/activemq-artemis:2.40.0-alpine`) next to mb2e, on a Docker network with the fixed name `mb2e`. The compose file of mbve declares that network as external and joins it. Neither service publishes a port. Artemis gets a 256 MB heap, only the core protocol, no web console, the queue `mb2e.video.snapshots`, and one login `apps` for both services; its password comes from the secret file `broker_password`. The database creates the roles and schemas `mb2e` and `mbve` on its first start. The mbve compose reads the two shared password files from the secrets folder of mb2e (`MB2E_SECRETS_DIR`).

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| A third compose file for the shared services | One more folder and one more start order to keep on the host (owner, 2026-12-06) |
| One compose file for every service | mbve could not be updated without the compose file of mb2e |
| A broker login per service | Needs a hand-written `broker.xml` and roles; both services are ours on a private network |

## Consequences

**Positive:**

- One `docker compose up` brings up the site engine and everything that mbve needs.
- A local run of both services in containers worked on 2026-12-06: mb2e, PostgreSQL, Artemis and mbve took about 650 MB together while idle.

**Negative — the cost we accept:**

- mbve depends on the mb2e compose: stopping it stops the database and the broker for mbve too.
- The secret files must stay readable by the container users (default file mode, a `700` folder), because compose mounts them as they are.

## Revisit when

A third service needs the database or the broker, or mbve must run without mb2e.
