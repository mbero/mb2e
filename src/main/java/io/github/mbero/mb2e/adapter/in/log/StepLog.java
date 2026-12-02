package io.github.mbero.mb2e.adapter.in.log;

import io.github.mbero.mb2e.domain.model.BuildReport;
import io.github.mbero.mb2e.domain.model.DeployReport;
import io.github.mbero.mb2e.domain.model.PublishReport;
import io.github.mbero.mb2e.domain.model.RunReport;
import io.github.mbero.mb2e.domain.model.StepResult;
import io.github.mbero.mb2e.domain.model.VideoHandoff;
import io.github.mbero.mb2e.domain.model.VideoReport;
import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.UUID;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Writes one {@code key=value} line per step to {@code mb2e.step}: ERROR if failed, WARN if refused, else INFO.
 * Free text is quoted and kept on one line. An optional log file also gets each stack trace; a file that
 * cannot be written gives a warning and never fails a run.
 */
public class StepLog {

    private static final Logger LOG = LoggerFactory.getLogger("mb2e.step");

    private final Path file;

    /** Creates the log; a null or blank file name switches the file off. */
    public StepLog(String fileName) {
        this.file = fileName == null || fileName.isBlank() ? null : Path.of(fileName);
    }

    /** Runs a step and logs the failure, with its stack trace, when it throws. */
    public <T> T guarded(String step, Supplier<T> call) {
        try {
            return call.get();
        } catch (RuntimeException failure) {
            failure(step, failure);
            throw failure;
        }
    }

    public void build(BuildReport report) {
        line("build", report.outcome(), report.traceId(), report.title(), report.detail(),
                "dryRun=" + report.dryRun() + " notes=" + report.noteCount() + " attachments="
                        + report.attachmentCount() + " emptyNotes="
                        + report.emptyNoteCount() + " unresolvedLinks=" + report.missingLinkCount()
                        + " missingFiles=" + report.missingAssetCount() + " bytes=" + report.outputBytes());
    }

    /** Logs a video selection with its counts; note paths stay in the report. */
    public void video(VideoReport report) {
        line("video", report.outcome(), report.traceId(), report.title(), report.detail(),
                "dryRun=true notes=" + report.scannedCount() + " candidates=" + report.candidates().size()
                        + " rejected=" + report.rejected().size());
    }

    public void publish(PublishReport report) {
        line("publish", report.outcome(), report.traceId(), report.title(), report.detail(),
                "dryRun=" + report.dryRun() + " changed=" + report.changedFileCount() + " deleted="
                        + report.deletedCount() + " media=" + report.mediaCount() + " mediaDeleted="
                        + report.mediaDeletedCount() + " mediaMissing=" + report.missingMediaCount());
    }

    /** Logs the outcome of one deployment with its attempts and the commits it used. */
    public void deploy(DeployReport report) {
        emit(report.outcome(), "step=deploy outcome=" + report.outcome() + " traceId=" + report.traceId()
                + " reason=" + quoted(report.reason()) + " attempts=" + report.attempts() + " sourceCommit="
                + commit(report.sourceCommit()) + " targetCommit=" + commit(report.targetCommit())
                + (report.title() == null ? "" : " title=" + quoted(report.title()))
                + (report.detail() == null ? "" : " detail=" + quoted(report.detail())));
    }

    /**
     * Logs one webhook delivery: {@code queued}, {@code coalesced}, {@code pong}, {@code ignored} or
     * {@code refused}, with the reason of an ignored or refused delivery and the GitHub delivery id.
     */
    public void webhook(String outcome, String reason, String delivery) {
        emit(outcome, "step=webhook outcome=" + outcome + (reason == null ? "" : " reason=" + quoted(reason))
                + " delivery=" + word(delivery));
    }

    /**
     * Logs one hand-over of the video candidates: {@code sent} with the counts, {@code refused} or {@code failed}
     * with the reason. The line never holds note text.
     */
    public void videoHandoff(VideoHandoff handoff) {
        emit(handoff.outcome(), "step=video-handoff outcome=" + handoff.outcome() + " traceId=" + handoff.traceId()
                + (handoff.detail() == null ? " candidates=" + handoff.candidateCount() + " rejected="
                        + handoff.rejectedCount() : " reason=" + quoted(handoff.detail())));
    }

    /** Logs the start of the server mode with the settings an operator needs to read the later lines. */
    public void start(String settings) {
        emit("started", "step=start outcome=started " + settings);
    }

    /**
     * Logs one event of the dashboard login: {@code success}, {@code denied}, {@code failed} or {@code logout}.
     * The line names only the GitHub login, never a token, a cookie or a code.
     */
    public void login(String event, String login) {
        emit("denied".equals(event) ? "refused" : event,
                "step=login outcome=" + event + " login=" + word(login));
    }

    /** Quotes a free text and keeps it on one line: line breaks become spaces, double quotes single quotes. */
    private static String quoted(String text) {
        return "\"" + (text == null ? "" : text.replaceAll("[\\r\\n]+", " ").replace('"', '\'').strip()) + "\"";
    }

    /** One unquoted word of at most 64 characters: blank becomes {@code -}, an unsafe character {@code _}. */
    private static String word(String text) {
        if (text == null || text.isBlank()) {
            return "-";
        }
        String safe = text.strip().replaceAll("[^A-Za-z0-9._@:/-]", "_");
        return safe.length() > 64 ? safe.substring(0, 64) : safe;
    }

    private static String commit(String id) {
        return id == null || id.isBlank() ? "-" : id;
    }

    /** Logs the two steps of a run; a step that did not happen shows as skipped or not_run. */
    public void run(RunReport report) {
        step("build", report.build(), report.traceId());
        step("publish", report.publish(), report.traceId());
    }

    private <T> void step(String name, StepResult<T> result, String traceId) {
        if (result.report() instanceof BuildReport report) {
            build(report);
        } else if (result.report() instanceof PublishReport report) {
            publish(report);
        } else {
            line(name, result.outcome(), traceId, null, null, "");
        }
    }

    /** Logs a step that ended with an exception, under a fresh trace id, and appends its stack trace to the file. */
    public void failure(String step, Throwable failure) {
        String traceId = UUID.randomUUID().toString();
        String line = "step=" + step + " outcome=failed traceId=" + traceId + " error=" + quoted(describe(failure));
        LOG.error(line);
        StringWriter trace = new StringWriter();
        failure.printStackTrace(new PrintWriter(trace));
        append(line + System.lineSeparator() + trace);
    }

    /** Returns the failure message, or its simple class name when the message is blank. */
    private static String describe(Throwable failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? failure.getClass().getSimpleName() : message;
    }

    /** The console line carries the title; the detail goes to the file only, because the report already shows it. */
    private void line(String step, String outcome, String traceId, String title, String detail, String counts) {
        String line = "step=" + step + " outcome=" + outcome + " traceId=" + traceId
                + (counts.isEmpty() ? "" : " " + counts) + (title == null ? "" : " title=" + quoted(title));
        log(outcome, line);
        append(detail == null ? line : line + " detail=" + quoted(detail));
    }

    private void emit(String outcome, String line) {
        log(outcome, line);
        append(line);
    }

    private static void log(String outcome, String line) {
        switch (outcome) {
            case "failed" -> LOG.error(line);
            case "refused" -> LOG.warn(line);
            default -> LOG.info(line);
        }
    }

    private void append(String text) {
        if (file == null) {
            return;
        }
        try {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, Instant.now() + " " + text + System.lineSeparator(), StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException failure) {
            LOG.warn("The log file {} cannot be written: {}", file, failure.getMessage());
        }
    }
}
