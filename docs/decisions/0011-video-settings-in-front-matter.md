---
title: Keep the per-note video settings in flat front matter keys
type: decision
status: current
updated: 2026-11-30
sources:
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoSettings.java
tags: [video]
---

# 0011 — Keep the per-note video settings in flat front matter keys

| Field | Value |
|---|---|
| Status | accepted |
| Date | 2026-11-30 |
| Deciders | Project owner |
| Supersedes | none |
| Superseded by | none |

## Context

Each video needs settings: the narration language (independent of the note language), the length, the voice and a revision number. Encoding them in tag combinations (`video-short-en`) multiplies tags and cannot hold a number. Obsidian Properties edits flat keys; the site parser of mb2e accepts only keys of letters, digits, `_` and `-`.

## Decision

A note holds its video settings in its front matter as flat dotted keys: `video.lang`, `video.length` (`short` ≈ 1 min or `standard` ≈ 3–5 min), `video.voice`, `video.revision` (a positive integer). A separate reader parses them, so the site output does not change. An unknown `video.*` key, a key that appears twice, or an invalid value rejects the note with a reason that names the key.

## Alternatives considered

| Option | Why we rejected it |
|---|---|
| Tag combinations | Many tags, no numbers, and hard to validate |
| A nested `video:` block | Obsidian Properties cannot edit nested keys |
| A sidecar file per note | A second file to keep beside each note |

## Consequences

**Positive:**

- Settings are visible and editable in Obsidian.
- A typo in a key is reported, not ignored.

**Negative — the cost we accept:**

- Front matter gets four more keys.
- Two front matter readers exist: one for the site, one for video settings.

## Revisit when

Obsidian Properties supports nested keys, or a setting needs a structure.
