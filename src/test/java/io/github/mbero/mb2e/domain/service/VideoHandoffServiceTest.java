package io.github.mbero.mb2e.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mbero.mb2e.domain.model.ConfiguredPaths;
import io.github.mbero.mb2e.domain.model.Vault;
import io.github.mbero.mb2e.domain.model.VaultNote;
import io.github.mbero.mb2e.domain.model.VideoHandoff;
import io.github.mbero.mb2e.domain.model.VideoSnapshot;
import io.github.mbero.mb2e.domain.port.out.OutboxFailure;
import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import io.github.mbero.mb2e.domain.port.out.VaultReader;
import io.github.mbero.mb2e.domain.port.out.VideoOutbox;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class VideoHandoffServiceTest {

    private final Map<String, String> notes = new LinkedHashMap<>();
    private final Set<String> unreadable = new java.util.HashSet<>();
    private final List<VideoSnapshot> sent = new ArrayList<>();
    private RuntimeException outboxFailure;

    private final VaultReader vault = new VaultReader() {
        @Override
        public Vault read() {
            List<VaultNote> list = new ArrayList<>();
            notes.forEach((path, text) -> list.add(new VaultNote(path, text.getBytes(StandardCharsets.UTF_8))));
            return new Vault("/vault", Vault.Status.OK, list, List.of());
        }

        @Override
        public byte[] readFile(String path) {
            if (unreadable.contains(path)) {
                throw new StoreFailure("Cannot read " + path, null);
            }
            return notes.get(path).getBytes(StandardCharsets.UTF_8);
        }
    };

    private final VideoOutbox outbox = snapshot -> {
        if (outboxFailure != null) {
            throw outboxFailure;
        }
        sent.add(snapshot);
    };

    private VideoHandoff handOff(ConfiguredPaths paths) {
        return new VideoHandoffService(new VideoService(vault, paths, "blog-ready", "video-ready", false), vault,
                outbox).handOff();
    }

    private VideoHandoff handOff() {
        return handOff(new ConfiguredPaths("/vault", null, null));
    }

    @Test
    void oneSnapshotCarriesTheCandidatesWithTheirTextAndTheRejectedNotesWithoutIt() {
        notes.put("ai/mcp.md", "﻿---\r\ntitle: MCP\r\ntags: [blog-ready, video-ready]\r\nvideo.lang: en\r\n"
                + "video.revision: 2\r\n---\r\n\r\nMCP connects tools.\r\n");
        notes.put("private/plan.md", "---\ntags: [video-ready]\nvideo.revision: 1\n---\nSecret plan.\n");
        notes.put("site-only.md", "---\ntags: [blog-ready]\n---\nOnly the site.\n");

        VideoHandoff result = handOff();

        assertThat(result.outcome()).isEqualTo(VideoHandoff.SENT);
        assertThat(result.candidateCount()).isEqualTo(1);
        assertThat(result.rejectedCount()).isEqualTo(1);
        assertThat(sent).hasSize(1);
        VideoSnapshot snapshot = sent.get(0);
        assertThat(snapshot.schemaVersion()).isEqualTo(1);
        assertThat(snapshot.traceId()).isEqualTo(result.traceId()).isNotBlank();
        assertThat(snapshot.siteTag()).isEqualTo("blog-ready");
        assertThat(snapshot.videoTag()).isEqualTo("video-ready");
        assertThat(snapshot.candidates()).containsExactly(
                new VideoSnapshot.Candidate("ai/mcp.md", 2, "en", "", "", "MCP connects tools."));
        assertThat(snapshot.rejected()).containsExactly(new VideoSnapshot.Rejection("private/plan.md",
                "not on the site: the note does not carry the tag 'blog-ready'"));
        assertThat(snapshot.toString()).doesNotContain("Secret plan", "Only the site");
    }

    @Test
    void aVaultWithoutCandidatesStillSendsASnapshotSoOldVideosAreWithdrawn() {
        notes.put("a.md", "---\ntags: [blog-ready]\n---\nText.\n");
        VideoHandoff result = handOff();
        assertThat(result.outcome()).isEqualTo(VideoHandoff.SENT);
        assertThat(sent).hasSize(1);
        assertThat(sent.get(0).candidates()).isEmpty();
    }

    @Test
    void anUnreadableCandidateFailsTheWholeHandoffAndSendsNothing() {
        notes.put("a.md", "---\ntags: [blog-ready, video-ready]\nvideo.revision: 1\n---\nA.\n");
        notes.put("b.md", "---\ntags: [blog-ready, video-ready]\nvideo.revision: 1\n---\nB.\n");
        unreadable.add("b.md");
        VideoHandoff result = handOff();
        assertThat(result.outcome()).isEqualTo(VideoHandoff.FAILED);
        assertThat(result.detail()).isEqualTo("Cannot read b.md");
        assertThat(sent).isEmpty();
    }

    @Test
    void anUnreachableQueueIsAFailure() {
        notes.put("a.md", "---\ntags: [blog-ready, video-ready]\nvideo.revision: 1\n---\nA.\n");
        outboxFailure = new OutboxFailure("The video queue 'q' cannot be reached (JMSRuntimeException)", null);
        VideoHandoff result = handOff();
        assertThat(result.outcome()).isEqualTo(VideoHandoff.FAILED);
        assertThat(result.detail()).contains("cannot be reached");
    }

    @Test
    void aRefusedSelectionSendsNothing() {
        VideoHandoff result = handOff(new ConfiguredPaths(null, null, null));
        assertThat(result.outcome()).isEqualTo(VideoHandoff.REFUSED);
        assertThat(result.detail()).isEqualTo("Required path is not set: The property mb2e.vault.path is not set.");
        assertThat(sent).isEmpty();
    }
}
