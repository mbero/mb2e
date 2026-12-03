package io.github.mbero.mb2e.domain.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mbero.mb2e.domain.model.ConfiguredPaths;
import io.github.mbero.mb2e.domain.model.Vault;
import io.github.mbero.mb2e.domain.model.VaultNote;
import io.github.mbero.mb2e.domain.model.VideoReport;
import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import io.github.mbero.mb2e.domain.port.out.VaultReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class VideoServiceTest {

    private static final ConfiguredPaths PATHS = new ConfiguredPaths("/vault", null, null);

    private static VaultNote note(String path, String... frontMatterLines) {
        String text = "---\n" + String.join("\n", frontMatterLines) + "\n---\nSecret body text.\n";
        return new VaultNote(path, text.getBytes(StandardCharsets.UTF_8));
    }

    private static VaultReader vaultOf(VaultNote... notes) {
        return reading(new Vault("/vault", Vault.Status.OK, List.of(notes), List.of()));
    }

    private static VaultReader reading(Vault vault) {
        return new VaultReader() {
            @Override
            public Vault read() {
                return vault;
            }

            @Override
            public byte[] readFile(String path) {
                throw new AssertionError("the video selection reads no attachment");
            }
        };
    }

    private static VideoReport plan(VaultReader vault) {
        return new VideoService(vault, PATHS, "blog-ready", "video-ready", false).plan();
    }

    @Test
    void aNoteWithBothTagsIsACandidateWithItsSettings() {
        VideoReport report = plan(vaultOf(note("ai/mcp.md", "tags: [blog-ready, video-ready]",
                "video.lang: en", "video.length: short", "video.voice: owner", "video.revision: 2")));
        assertThat(report.outcome()).isEqualTo("ok");
        assertThat(report.candidates()).containsExactly(new VideoReport.Candidate("ai/mcp.md", "en", "short", "owner", 2));
        assertThat(report.rejected()).isEmpty();
        assertThat(report.scannedCount()).isEqualTo(1);
        assertThat(report.siteTag()).isEqualTo("blog-ready");
        assertThat(report.videoTag()).isEqualTo("video-ready");
    }

    @Test
    void aNoteWithOnlyTheVideoTagIsRejectedAndItsContentNeverReachesTheReport() {
        VideoReport report = plan(vaultOf(note("private.md", "tags: [video-ready]", "video.revision: 1")));
        assertThat(report.candidates()).isEmpty();
        assertThat(report.rejected()).containsExactly(new VideoReport.Rejection("private.md",
                "not on the site: the note does not carry the tag 'blog-ready'"));
        assertThat(report.toString()).doesNotContain("Secret body text");
    }

    @Test
    void aNoteWithoutTheVideoTagIsNotListed() {
        VideoReport report = plan(vaultOf(note("site-only.md", "tags: [blog-ready]", "video.revision: 1")));
        assertThat(report.candidates()).isEmpty();
        assertThat(report.rejected()).isEmpty();
        assertThat(report.scannedCount()).isEqualTo(1);
    }

    @Test
    void theVideoTagIsMatchedLikeTheSiteTag() {
        VideoReport report = plan(vaultOf(note("a.md", "tags:", "  - \"#Blog-Ready\"", "  - '#VIDEO-ready'",
                "video.revision: 1")));
        assertThat(report.candidates()).extracting(VideoReport.Candidate::note).containsExactly("a.md");
    }

    @Test
    void inlineTagsCountOnlyWhenTheyAreSwitchedOn() {
        String text = "---\nvideo.revision: 1\n---\nBody #blog-ready #video-ready\n";
        VaultReader vault = vaultOf(new VaultNote("inline.md", text.getBytes(StandardCharsets.UTF_8)));
        assertThat(plan(vault).candidates()).isEmpty();
        VideoReport on = new VideoService(vault, PATHS, "blog-ready", "video-ready", true).plan();
        assertThat(on.candidates()).extracting(VideoReport.Candidate::note).containsExactly("inline.md");
    }

    @Test
    void invalidSettingsRejectTheNoteWithTheKeyInTheReason() {
        VideoReport report = plan(vaultOf(note("b.md", "tags: [blog-ready, video-ready]", "video.length: long",
                "video.revision: 1"), note("a.md", "tags: [blog-ready, video-ready]")));
        assertThat(report.rejected()).containsExactly(
                new VideoReport.Rejection("a.md", "video.revision is missing"),
                new VideoReport.Rejection("b.md", "video.length must be short or standard, not 'long'"));
    }

    @Test
    void candidatesAreSortedByPath() {
        VideoReport report = plan(vaultOf(note("z.md", "tags: [blog-ready, video-ready]", "video.revision: 1"),
                note("a/b.md", "tags: [blog-ready, video-ready]", "video.revision: 1")));
        assertThat(report.candidates()).extracting(VideoReport.Candidate::note).containsExactly("a/b.md", "z.md");
    }

    @Test
    void aVaultWithoutCandidatesIsNotARefusal() {
        VideoReport report = plan(vaultOf());
        assertThat(report.outcome()).isEqualTo("ok");
        assertThat(report.candidates()).isEmpty();
    }

    @Test
    void anUnsetMissingOrUnreadableVaultIsRefusedWithItsReason() {
        VideoReport unset = new VideoService(vaultOf(), new ConfiguredPaths(null, null, null), "blog-ready",
                "video-ready", false).plan();
        assertThat(unset.outcome()).isEqualTo("refused");
        assertThat(unset.detail()).isEqualTo("The property mb2e.vault.path is not set.");

        VideoReport missing = plan(reading(Vault.unusable("/gone", Vault.Status.MISSING)));
        assertThat(missing.title()).isEqualTo("Vault directory not found");
        assertThat(missing.detail()).contains("/gone");

        VideoReport notADirectory = plan(reading(Vault.unusable("/file", Vault.Status.NOT_A_DIRECTORY)));
        assertThat(notADirectory.title()).isEqualTo("Vault path is not a directory");

        VideoReport unreadable = plan(new VaultReader() {
            @Override
            public Vault read() {
                throw new StoreFailure("Cannot read /vault/x.md", null);
            }

            @Override
            public byte[] readFile(String path) {
                throw new AssertionError();
            }
        });
        assertThat(unreadable.title()).isEqualTo("The video selection could not complete");
        assertThat(unreadable.detail()).isEqualTo("Cannot read /vault/x.md");
    }

    @Test
    void theTemplatePathIsNotNeeded() {
        assertThat(plan(vaultOf()).isRefused()).isFalse();
    }
}
