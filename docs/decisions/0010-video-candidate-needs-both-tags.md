---
title: A note becomes a video candidate only with both the site tag and the video tag
type: decision
status: current
updated: 2026-11-30
sources:
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoService.java
  - src/main/java/io/github/mbero/mb2e/infrastructure/config/Mb2eProperties.java
tags: [video]
---

# 0010 — A note becomes a video candidate only with both the site tag and the video tag

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-11-30 |
| Deciders | Project owner |
| Supersedes | none |
| Superseded by | none |

## Context

A video publishes the content of a note on a public channel. The vault mixes private and published notes; the site tag (`mb2e.tag`, default `blog-ready`) is the only signal that a note may be public (BR-001). The owner wants to choose per note which published notes also become videos.

## Decision

A note is a video candidate only when it carries **both** the site tag and the video tag `mb2e.video.tag` (default `video-ready`). The video tag uses the same matching as the site tag: no letter case, quotes or leading `#`, and inline tags only when `mb2e.inline-tags` is on (BR-002, BR-003). A note with the video tag but without the site tag is reported as rejected, with its path and the reason, and its content is never used.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| The video tag alone | A private note could reach a public video by one wrong tag |
| All published notes become videos | Most notes do not suit a narrated video, and each video costs money |
| A list of notes in the configuration | A second place to keep in sync with the vault; tags already live in the notes |

## Consequences

**Positive:**

- The site tag keeps one meaning: "this note may be public".
- The author sees a forgotten site tag in the dry-run report.

**Negative — the cost we accept:**

- Two tags per video note.
- A note withdrawn from the site also leaves the video work; a video already uploaded is not removed by mb2e.

## Revisit when

The owner wants videos of notes that are not on the site.
