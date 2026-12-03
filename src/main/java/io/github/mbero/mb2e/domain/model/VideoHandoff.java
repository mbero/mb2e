package io.github.mbero.mb2e.domain.model;

/**
 * Result of one hand-over of the video candidates to mbve: sent with its counts, refused because the vault could
 * not be planned, or failed because a note or the queue could not be reached. It never holds note text.
 */
public record VideoHandoff(String traceId, String outcome, String detail, int candidateCount, int rejectedCount) {

    public static final String SENT = "sent";
    public static final String REFUSED = "refused";
    public static final String FAILED = "failed";
}
