---
title: Video mode — which notes qualify for a narrated video
type: knowledge
status: current
updated: 2026-12-02
sources:
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoService.java
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoSettings.java
  - src/main/java/io/github/mbero/mb2e/adapter/in/shell/VideoCommand.java
  - docs/decisions/0010-video-candidate-needs-both-tags.md
  - src/main/java/io/github/mbero/mb2e/domain/service/VideoHandoffService.java
  - docs/decisions/0014-video-candidates-go-to-mbve-over-artemis.md
tags: [video]
---

# Video mode

## Summary

- A note qualifies for a video only with both tags, `blog-ready` and `video-ready`, and a valid `video.revision`.
- `mb2e video --dry-run` lists the candidates and the rejected notes with the reason; it writes nothing.
- In the server mode, after each successful deployment, mb2e sends one snapshot of the candidates (with their text) to an ActiveMQ Artemis queue; the video engine [mbve](https://github.com/mbero/mbve) makes the videos (epic mbero/mbve#1).
- mb2e writes no storyboard, audio or video itself.

---

## Q: How do I mark a note for a video, and how do I check it?

**Date:** 2026-11-30
**Answered from:** code

### Answer

Add both tags and the video settings to the front matter:

```yaml
---
tags: [blog-ready, video-ready]
video.revision: 1        # required; raise it to ask for a new video
video.lang: en           # optional; a language code (en, pl, pl-PL)
video.length: short      # optional; short (about 1 min) or standard (3-5 min)
video.voice: owner       # optional; at most 64 characters
---
```

Run `mb2e video --dry-run` (add `--json` for scripts). The report shows the vault, the two tags, the number of scanned notes, each candidate with its settings (`-` when a setting is not set) and each rejected note with the reason.

A note is rejected when:

- it has `video-ready` but not `blog-ready` (its content is never used);
- `video.revision` is missing or is not a positive whole number;
- `video.length` or `video.lang` has an invalid value, or `video.voice` is longer than 64 characters;
- a `video.*` key is unknown (for example a typo) or appears twice.

Notes without `video-ready` are not listed. Only `--dry-run` exists for now; `mb2e video` without it is refused. The tag is set by `mb2e.video.tag`.

### Evidence

| Claim | Source |
|---|---|
| Both tags, matched like the site tag | `VideoService.select`, `VideoServiceTest` |
| Settings and their checks | `VideoSettings.check`, `VideoSettingsTest` |
| Text and JSON report, refusal without `--dry-run` | `VideoCommand`, `VideoCommandTest` |
| A real vault of 1303 notes gave 0 candidates on 2026-11-30 (no note had `video-ready` yet) | `java -jar target/mb2e.jar video --dry-run` |

### Hypothesis — not verified

- The default of `video.lang` when it is not set is an open owner question (epic #11); the report shows `-`.

---

## Q: How do the candidates reach mbve?

**Date:** 2026-12-02
**Answered from:** code

### Answer

1. A deployment ends `deployed` or `up_to_date`; `DeployQueue` hands its report to `VideoQueue` after the run is recorded.
2. `VideoQueue` runs `VideoHandoffService` on its own thread `mb2e-video`, one run and one waiting run at most.
3. The service plans the candidates as `video --dry-run` does, reads the text of each candidate below its front matter, and sends one `VideoSnapshot` through `ArtemisVideoOutbox`: a persistent JSON text message with the properties `schemaVersion` and `traceId`.
4. A rejected note goes into the snapshot with its reason only. A vault without candidates still sends an empty snapshot, so mbve withdraws old videos.
5. One line `step=video-handoff outcome=sent|refused|failed` per hand-over. A note that cannot be read, or a broker that does not answer within 10 s, gives `failed` and nothing is sent.
6. Without `MB2E_VIDEO_BROKER_URL` none of these beans exist. The message contract is in `docs/context/ecosystem.md`.

### Evidence

- `domain/service/VideoHandoffService.java`, `adapter/out/messaging/ArtemisVideoOutbox.java`, `adapter/in/web/VideoQueue.java`, `infrastructure/config/VideoConfig.java`
- Tests: `VideoHandoffServiceTest`, `ArtemisVideoOutboxTest` (embedded broker), `ServerModeEndToEndTest` (a real deployment puts one snapshot on the queue)

