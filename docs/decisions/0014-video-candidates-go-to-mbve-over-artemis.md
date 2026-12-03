---
title: Hand the video candidates to mbve as one snapshot per deployment over ActiveMQ Artemis
type: decision
status: current
updated: 2026-12-02
sources:
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoHandoffService.java
  - src/main/java/io/github/mbero/mb2e/domain/model/VideoSnapshot.java
  - src/main/java/io/github/mbero/mb2e/adapter/out/messaging/ArtemisVideoOutbox.java
  - src/main/java/io/github/mbero/mb2e/adapter/in/web/VideoQueue.java
  - src/main/java/io/github/mbero/mb2e/infrastructure/config/VideoConfig.java
tags: [video, messaging]
---

# 0014 — Hand the video candidates to mbve as one snapshot per deployment over ActiveMQ Artemis

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-12-02 |
| Deciders | Project owner (2026-12-02) |
| Supersedes | [0013](0013-video-dry-run-in-the-cli.md), in part: the later `mb2e video render` |
| Superseded by | none |

## Context

The video work (storyboard, narration, render, upload) moved to its own service, mbve (github.com/mbero/mbve). mb2e already selects the video candidates (ADRs 0010–0012) and is the only service that reads the vault. A deployment must not wait for video work, and mbve may be down while mb2e deploys.

## Decision

After each deployment that ends `deployed` or `up_to_date`, the server mode builds **one snapshot** of the video candidates and sends it as one persistent JSON text message to an **ActiveMQ Artemis** queue (default `mb2e.video.snapshots`). The snapshot holds the schema version, the trace id, the two tags, each candidate with its settings and its text below the front matter, and each rejected note with its reason but without text. The hand-over runs on its own worker thread with one waiting slot (`VideoQueue`), after the deployment is recorded; a broker that does not answer fails the hand-over after 10 seconds and is one `step=video-handoff outcome=failed` line. A note that cannot be read fails the whole hand-over, because mbve would take a missing note for a withdrawn one. Without `MB2E_VIDEO_BROKER_URL` nothing is sent. Rendering is mbve's: mb2e gets no `video render` command.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| mb2e calls an HTTP endpoint of mbve | A call fails while mbve is down; mb2e would need retries |
| mbve clones the notes repository itself | mbve would see every private note and repeat the selection rules |
| One message per note | mbve could not see which notes lost a tag without extra messages |
| Send inside the deployment run | A broker problem would slow or fail a deployment |

## Consequences

**Positive:**

- Only notes that are on the site leave mb2e, and only their text below the front matter.
- A snapshot waits on the broker while mbve is down; the next deployment sends the full state again.

**Negative — the cost we accept:**

- One more container on the host (the broker) and a contract with another repository: a change needs a new `schemaVersion` on both sides.
- A lost hand-over (broker down) is repaired only by the next deployment.

## Revisit when

The snapshot grows past the broker message limit, or mbve needs to answer mb2e (the YouTube id for the site, mbve P6).
