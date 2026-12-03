---
title: Make a new video only when video.revision changes
type: decision
status: current
updated: 2026-11-30
sources:
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoSettings.java
tags: [video]
---

# 0012 — Make a new video only when video.revision changes

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-11-30 |
| Deciders | Project owner |
| Supersedes | none |
| Superseded by | none |

## Context

Narration and rendering cost money and minutes. Notes change often: a typo fix or a new link must not start a new video. The author knows when a change is worth a new video.

## Decision

A new video is made only when `video.revision` of a note differs from the revision of its last video. Any other edit of the note starts nothing. `video.revision` is required: a candidate without it is rejected with the reason `video.revision is missing`. Until the video state is stored (phase P2), the dry-run report only shows the revision.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| A new video on every content change | Paid work for each typo fix |
| A content hash | The same problem as above, hidden |
| A manual trigger in the dashboard only | The intent belongs to the note, and the CLI needs it too |

## Consequences

**Positive:**

- The author controls cost with one number.
- A template fix can re-render without a new revision (see the audio cache decision of phase P4).

**Negative — the cost we accept:**

- The author must remember to raise the number.
- A video can stay behind its note.

## Revisit when

The owner wants automatic videos for small changes.
