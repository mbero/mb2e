---
title: Offer the video selection as a CLI dry run before any server work
type: decision
status: current
updated: 2026-11-30
sources:
  - src/main/java/io/github/mbero/mb2e/adapter/in/shell/VideoCommand.java
  - src/main/java/io/github/mbero/mb2e/domain/port/in/VideoUseCase.java
tags: [video]
---

# 0013 — Offer the video selection as a CLI dry run before any server work

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-11-30 |
| Deciders | Project owner |
| Supersedes | none |
| Superseded by | [0014](0014-video-candidates-go-to-mbve-over-artemis.md), in part |

## Context

The author needs to see which notes qualify for a video, and why the others do not, before any paid step and without the server. The CLI already offers dry runs for `build` and `run` (BR-011).

## Decision

The CLI gets the command `mb2e video --dry-run`. It reads the vault, lists the candidates with their settings and the rejected notes with the reason, as text or with `--json`, and writes nothing. Exit code 0 when the vault could be read, 1 when it was refused. `mb2e video` without `--dry-run` is refused in this phase. A later phase adds `mb2e video render <note>`.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Only a dashboard view | Needs the server and a login for a local check |
| A flag on `build` | Mixes two reports and changes the `build` contract |

## Consequences

**Positive:**

- The selection rules are testable from a terminal.
- The commands `build`, `publish` and `run` keep their contract.

**Negative — the cost we accept:**

- One more command in the usage text and the README.

## Revisit when

The video work moves out of mb2e.
