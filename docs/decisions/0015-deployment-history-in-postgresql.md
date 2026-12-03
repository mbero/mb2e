---
title: Keep the deployment history in PostgreSQL, one instance per host and one schema per service
type: decision
status: current
updated: 2026-12-02
sources:
  - src/main/java/io/github/mbero/mb2e/adapter/out/persistence/PostgresDeploymentHistory.java
  - src/main/java/io/github/mbero/mb2e/adapter/out/persistence/DatabaseSchema.java
  - src/main/resources/db/migration/V1__create_deployments.sql
  - src/main/java/io/github/mbero/mb2e/infrastructure/config/ServerConfig.java
  - docker-compose.yml
  - deploy/postgres/init-roles.sh
tags: [server-mode, dashboard, persistence]
---

# 0015 — Keep the deployment history in PostgreSQL, one instance per host and one schema per service

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-02 |
| Deciders | Project owner (2026-12-02) |
| Supersedes | [0006](0006-deployment-history-in-sqlite.md) |
| Superseded by | none |

The number 0015 follows the ADRs 0010–0014 of the video work on another branch.

## Context

The owner wants mb2e and the video engine mbve to run on the production-style stack that he practises: PostgreSQL with schema migrations. Both services run on one small host (mikr.us 3.5, 4 GB of memory). The history stays small: a few rows an hour, at most 500 rows read.

## Decision

The deployment history moves from the SQLite file `history.db` to the table `deployments` in a PostgreSQL schema (default `mb2e`). One PostgreSQL 18 instance serves every service of the host; each service has its own login role, which owns its schema and nothing else. Flyway migrates the schema at start-up from `db/migration`; a database that cannot be reached or migrated stops the start. The service opens plain JDBC connections through `PGSimpleDataSource` with a connect limit of 5 s and a socket limit of 30 s; no pool, because the service makes a few calls an hour. A write failure after the start is still one `step=history` line and never fails a deployment. The old `history.db` is not moved: the history starts empty.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Keep SQLite (ADR 0006) | Lightest, but the owner wants to practise PostgreSQL; mbve needs a database server anyway |
| One PostgreSQL instance per service | Twice the memory on a 4 GB host for no isolation that roles and schemas do not give |
| The shared PostgreSQL of the hosting provider | Version 12 (end of life), a 200 MB limit, and it can be suspended |
| A connection pool (HikariCP) | Holds idle connections for a few calls an hour |
| Spring Boot auto-configuration of the data source and Flyway | The CLI shares the artifact and must never touch a database |

## Consequences

**Positive:**

- One database to back up with `pg_dump` for both services.
- The schema changes only through versioned migrations.

**Negative — the cost we accept:**

- A second container in the compose file and about 100 MB more memory.
- The server mode does not start without the database; the tests need Docker (Testcontainers).

## Revisit when

A third service joins the host, or the history needs more than one table.
