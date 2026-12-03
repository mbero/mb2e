package io.github.mbero.mb2e.domain.model;

import java.util.List;

/**
 * All video candidates of the site at one successful deployment, as the video engine receives them. A note that
 * is missing from the candidates is no longer a candidate; a rejected note carries the reason, never its text.
 */
public record VideoSnapshot(int schemaVersion, String traceId, String siteTag, String videoTag,
        List<Candidate> candidates, List<Rejection> rejected) {

    /** The snapshot version that this mb2e writes. */
    public static final int SCHEMA_VERSION = 1;

    public VideoSnapshot {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
        rejected = rejected == null ? List.of() : List.copyOf(rejected);
    }

    /** A note with both tags: its video settings and its text below the front matter. */
    public record Candidate(String note, int revision, String lang, String length, String voice, String text) {
    }

    /** A note with the video tag that does not qualify, and why. */
    public record Rejection(String note, String reason) {
    }
}
