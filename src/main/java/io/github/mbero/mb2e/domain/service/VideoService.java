package io.github.mbero.mb2e.domain.service;

import io.github.mbero.mb2e.domain.model.ConfiguredPaths;
import io.github.mbero.mb2e.domain.model.Vault;
import io.github.mbero.mb2e.domain.model.VaultNote;
import io.github.mbero.mb2e.domain.model.VideoReport;
import io.github.mbero.mb2e.domain.port.in.VideoUseCase;
import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import io.github.mbero.mb2e.domain.port.out.VaultReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Decides which notes qualify for a video: a note needs both the site tag and the video tag, and
 * valid video settings. It reads the vault only and never puts note content into the report.
 */
public class VideoService implements VideoUseCase {

    private final VaultReader vaultReader;
    private final ConfiguredPaths paths;
    private final String siteTag;
    private final String videoTag;
    private final boolean inlineTags;

    public VideoService(VaultReader vaultReader, ConfiguredPaths paths, String siteTag, String videoTag,
            boolean inlineTags) {
        this.vaultReader = vaultReader;
        this.paths = paths;
        this.siteTag = Selection.cleanTag(siteTag);
        this.videoTag = Selection.cleanTag(videoTag);
        this.inlineTags = inlineTags;
    }

    @Override
    public VideoReport plan() {
        String traceId = UUID.randomUUID().toString();
        if (paths.vault() == null) {
            return refused(traceId, "Required path is not set",
                    "The property " + ConfiguredPaths.VAULT_KEY + " is not set.");
        }
        try {
            Vault vault = vaultReader.read();
            return switch (vault.status()) {
                case MISSING -> refused(traceId, "Vault directory not found",
                        "The vault directory '" + vault.path() + "' does not exist.");
                case NOT_A_DIRECTORY -> refused(traceId, "Vault path is not a directory",
                        "The vault path '" + vault.path() + "' is not a directory.");
                default -> select(traceId, vault);
            };
        } catch (StoreFailure failure) {
            return refused(traceId, "The video selection could not complete", failure.getMessage());
        }
    }

    private VideoReport select(String traceId, Vault vault) {
        List<VideoReport.Candidate> candidates = new ArrayList<>();
        List<VideoReport.Rejection> rejected = new ArrayList<>();
        for (VaultNote note : vault.notes()) {
            String text = Selection.normalise(new String(note.bytes(), StandardCharsets.UTF_8));
            if (!Selection.selects(text, videoTag, inlineTags)) {
                continue;
            }
            if (!Selection.selects(text, siteTag, inlineTags)) {
                rejected.add(new VideoReport.Rejection(note.path(),
                        "not on the site: the note does not carry the tag '" + siteTag + "'"));
                continue;
            }
            VideoSettings.Read settings = VideoSettings.read(text);
            if (settings.problem() != null) {
                rejected.add(new VideoReport.Rejection(note.path(), settings.problem()));
            } else {
                candidates.add(new VideoReport.Candidate(note.path(), settings.lang(), settings.length(),
                        settings.voice(), settings.revision()));
            }
        }
        candidates.sort(Comparator.comparing(VideoReport.Candidate::note));
        rejected.sort(Comparator.comparing(VideoReport.Rejection::note));
        return new VideoReport(traceId, VideoReport.OK, null, null, paths.vault(), siteTag, videoTag,
                vault.notes().size(), candidates, rejected);
    }

    private VideoReport refused(String traceId, String title, String detail) {
        return VideoReport.refused(traceId, title, detail, paths.vault(), siteTag, videoTag);
    }
}
