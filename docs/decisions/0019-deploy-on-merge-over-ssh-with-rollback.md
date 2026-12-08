---
title: Deploy each merge to main over SSH, with an automatic rollback
type: decision
status: current
updated: 2026-12-08
sources:
  - .github/workflows/deploy.yml
  - deploy/cd/mb2e-deploy.sh
  - deploy/cd/mb2e-deploy-gate.sh
  - deploy/cd/install.sh
tags: [deploy, ci]
---

# 0019 — Deploy each merge to main over SSH, with an automatic rollback

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-08 |
| Deciders | Project owner |
| Supersedes | none |
| Superseded by | none |

## Context

Each release needed a manual build under emulation on the workstation (about 5.5 minutes), `docker save | ssh docker load`, a copy of the compose files and `docker compose up -d`. The owner wants a merge to `main` to end with the new version running, without a manual step.

## Decision

The workflow `deploy.yml` runs on each push to `main`: tests, an `linux/amd64` image pushed to the public package `ghcr.io/mbero/mb2e` with the commit SHA as its tag, then a job in the GitHub environment `production` (branch `main` only) that connects over SSH as the user `deploy`. That key has a forced command (`mb2e-deploy-gate`) that accepts only `mb2e <commit SHA>` and runs one sudo command, `mb2e-deploy`, as root. The deploy reads `docker-compose.yml` and `deploy/` of the same commit from standard input, pulls the image, backs up the database, tags the image `mb2e:prod`, starts it and waits for the health check. When the new version is not healthy, the previous image and files come back and the job fails. No approval gate: the rollback and the failed job are the safety net.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Self-hosted runner on the server | The repository is public: code from a fork could reach the server; the runner takes memory and the only vCPU |
| The server polls the registry (Watchtower) | No backup before the deploy, no health check with rollback, no result in GitHub |
| Deploy key of root with a forced command | A bug in the script would run with a root login; a separate user with one sudo command is narrower |
| Private package | The server would need a registry token; the image holds no secret |
| Approval gate before production | The owner chose automatic deploys; a failed health check already restores the previous version |

## Consequences

**Positive:**

- A merged pull request is live in about 10 minutes, and nobody logs in to the server.
- A broken image is replaced by the previous one in under a minute when its container keeps restarting (tested on 2026-12-08).
- "Run workflow" with a SHA deploys any image that GHCR holds, which is also the manual rollback.

**Negative — the cost we accept:**

- A change in `deploy/cd/` reaches the server only through `sh deploy/cd/install.sh` by hand: the deploy never replaces its own entry point.
- A schema migration cannot be undone by an older image; migrations stay additive, and a destructive change goes out in two releases.
- The deploy restarts mb2e; a webhook delivery during the restart fails, and the start-up sync catches the push up.

## Revisit when

mbve joins the same deploy, or the image grows so large that the pull on the server takes minutes.
