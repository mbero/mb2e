package io.github.mbero.mb2e.domain.model;

import java.util.List;

/**
 * Result of a video selection: the notes that qualify for a video with their settings, and the
 * notes that carry the video tag but do not qualify, each with the reason. It never holds note content.
 */
public record VideoReport(String traceId, String outcome, String title, String detail, String vaultPath,
        String siteTag, String videoTag, int scannedCount, List<Candidate> candidates, List<Rejection> rejected) {

    public static final String OK = "ok";
    public static final String REFUSED = "refused";

    /** A note that qualifies; an empty text means the setting is not set. */
    public record Candidate(String note, String lang, String length, String voice, int revision) {
    }

    /** A note with the video tag that does not qualify, and why. */
    public record Rejection(String note, String reason) {
    }

    public VideoReport {
        candidates = List.copyOf(candidates);
        rejected = List.copyOf(rejected);
    }

    public static VideoReport refused(String traceId, String title, String detail, String vaultPath,
            String siteTag, String videoTag) {
        return new VideoReport(traceId, REFUSED, title, detail, vaultPath, siteTag, videoTag, 0, List.of(), List.of());
    }

    public boolean isRefused() {
        return REFUSED.equals(outcome);
    }
}
