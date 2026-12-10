---
title: Deploy to k3s through the same forced SSH command, with an image overlay and rollout undo
type: decision
status: current
updated: 2026-12-10
sources:
  - deploy/cd/mb2e-deploy-k8s.sh
  - deploy/cd/install.sh
  - deploy/backup/backup-database.sh
  - deploy/backup/restore-test.sh
tags: [deploy, ci, kubernetes]
---

# 0022 — Deploy to k3s through the same forced SSH command, with an image overlay and rollout undo

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-10 |
| Deciders | Project owner (2026-12-10) |
| Supersedes | none (it replaces the compose part of 0019 from the cutover on) |
| Superseded by | none |

## Context

ADR 0019 deploys each merge to `main` over SSH: a forced command accepts `mb2e <commit SHA>`, and one sudo command runs compose with a rollback. ADR 0020 moves mb2e, PostgreSQL and Artemis to k3s, and ADR 0021 keeps the manifests as Kustomize overlays. The deploy must keep the narrow key, the database backup before the start and the automatic rollback.

## Decision

The gate, the user `deploy`, the key and the workflow stay as they are. `TARGET=k8s sh deploy/cd/install.sh` installs `deploy/cd/mb2e-deploy-k8s.sh` as the one sudo command instead of the compose script. It checks the archive of the commit as before, pulls `ghcr.io/mbero/mb2e:<sha>` with `crictl`, dumps the database from the pod `postgres-0`, writes a one-file Kustomize overlay that points at `deploy/k8s/overlays/mb2e` of the commit and sets the image, and runs `kubectl apply -k`. It waits for `rollout status` and for `/healthz` inside the pod to report the commit; a pod that restarts more than twice or a timeout of 6 minutes runs `rollout undo`. The backup scripts read the database through `kubectl exec` when `KUBE_NAMESPACE` is set.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Argo CD or Flux in the cluster | A controller and its memory on a 4 GB host for one service; the deploy result would leave GitHub Actions |
| `kubectl set image` only | The manifests of the commit would not reach the cluster; a change of a probe or a limit would need a second path |
| A text replacement of the image tag | ADR 0021 asks for Kustomize; an overlay with `images:` is exact and needs no `kustomize` binary |
| A kubeconfig in GitHub | Opens the API server to the runner; the forced SSH command keeps one narrow entry |

## Consequences

**Positive:**

- One entry point for both deploys; the switch at the cutover is one install command, and the way back is the same command with `TARGET=compose`.
- The rollback test can run in `mb2e-staging` with another image, without touching production.

**Negative — the cost we accept:**

- The strategy `Recreate` stops the old pod first, so each deploy has a gap of about the start time of mb2e (about 85 s in the rehearsal).
- `rollout undo` restores only the Deployment; a change of PostgreSQL or Artemis in the same commit stays applied.

## Revisit when

A second replica becomes possible (the workspace lock), or a second service deploys to the same cluster.
