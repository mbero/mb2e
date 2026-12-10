---
title: Keep the Kubernetes manifests as plain YAML with Kustomize overlays
type: decision
status: current
updated: 2026-12-10
sources: []
tags: [deployment, kubernetes]
---

# 0021 — Keep the Kubernetes manifests as plain YAML with Kustomize overlays

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-10 |
| Deciders | Project owner (2026-12-10) |
| Supersedes | none |
| Superseded by | none |

## Context

mb2e, PostgreSQL and Artemis move to k3s (ADR 0020). The cluster needs the same workloads twice: in the namespace `mb2e` for production and in `mb2e-staging` for the rehearsal before the cutover. The two differ only in the namespace, the volume size and a few settings. The owner learns Kubernetes and wants to read what the cluster runs.

## Decision

The manifests live in `deploy/k8s/` as plain YAML: one `base` and one overlay per namespace, joined by Kustomize (`kubectl apply -k`). The image tag of a deploy is set with `kustomize edit set image`, not by a text replacement. The build workflow renders each overlay with `kubectl kustomize` and checks the result against the Kubernetes schema.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| A Helm chart | Templates hide the YAML that reaches the cluster; one service with two namespaces does not need a package format (owner, 2026-12-10) |
| Plain YAML without overlays | Each change to production would need a second, hand-made change to the rehearsal copy |
| Public charts for PostgreSQL and Artemis | Many settings and side containers for a 4 GB host; the compose settings would have to be found again inside a foreign chart |

## Consequences

**Positive:**

- What the repository holds is what the cluster runs; a review reads the YAML directly.
- `kubectl` already contains Kustomize, so the server needs no new tool.

**Negative — the cost we accept:**

- No release history inside the cluster: the rollback is `kubectl rollout undo` or a deploy of an older commit.
- Values shared by many files, such as the memory limits, repeat in the YAML or need a patch.

## Revisit when

A third environment appears, or other people install the service on their own clusters.
