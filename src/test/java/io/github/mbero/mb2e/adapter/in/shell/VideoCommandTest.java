package io.github.mbero.mb2e.adapter.in.shell;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.mbero.mb2e.adapter.in.log.StepLog;
import io.github.mbero.mb2e.domain.model.VideoReport;
import io.github.mbero.mb2e.domain.port.in.VideoUseCase;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.List;
import org.junit.jupiter.api.Test;

class VideoCommandTest {

    private final StepLog log = new StepLog("");

    private static final VideoReport PLANNED = new VideoReport("t-v", "ok", null, null, "/v", "blog-ready",
            "video-ready", 7,
            List.of(new VideoReport.Candidate("ai/mcp.md", "en", "short", "owner", 2),
                    new VideoReport.Candidate("b.md", "", "", "", 1)),
            List.of(new VideoReport.Rejection("private.md",
                    "not on the site: the note does not carry the tag 'blog-ready'")));

    private static String printed(Runnable call) {
        PrintStream original = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true));
        try {
            call.run();
        } finally {
            System.setOut(original);
        }
        return captured.toString();
    }

    private VideoCommand command(VideoReport report) {
        VideoUseCase use = () -> report;
        return new VideoCommand(use, log);
    }

    @Test
    void theDryRunListsCandidatesWithTheirSettingsAndRejectedNotesWithTheReason() {
        String text = command(PLANNED).video(ShellContexts.of("video"), false, true);
        assertThat(text).contains("[dry run] nothing is written anywhere", "Vault:               /v",
                "Tags:                blog-ready + video-ready", "Notes scanned:       7", "Candidates:          2",
                "  ai/mcp.md  revision 2, lang en, length short, voice owner",
                "  b.md  revision 1, lang -, length -, voice -", "Rejected:            1",
                "  private.md  not on the site: the note does not carry the tag 'blog-ready'")
                .endsWith("Trace id: t-v");
    }

    @Test
    void theDryRunPrintsOneJsonObjectWithJson() {
        String json = command(PLANNED).video(ShellContexts.of("video"), true, true);
        assertThat(json).startsWith("{\"outcome\":\"ok\",\"traceId\":\"t-v\"").contains("\"dryRun\":true",
                "\"siteTag\":\"blog-ready\"", "\"videoTag\":\"video-ready\"", "\"scannedCount\":7",
                "\"candidates\":[{\"note\":\"ai/mcp.md\",\"lang\":\"en\",\"length\":\"short\","
                        + "\"voice\":\"owner\",\"revision\":2}",
                "{\"note\":\"b.md\",\"lang\":null,\"length\":null,\"voice\":null,\"revision\":1}",
                "\"rejected\":[{\"note\":\"private.md\",\"reason\":\"not on the site").endsWith("}");
    }

    @Test
    void withoutDryRunTheCommandIsRefusedBeforeTheVaultIsRead() {
        VideoUseCase never = () -> {
            throw new AssertionError("the vault must not be read");
        };
        assertThatThrownBy(() -> new VideoCommand(never, log).video(ShellContexts.of("video"), false, false))
                .isInstanceOf(ShellRefusal.class)
                .hasMessage("The command 'video' works only with --dry-run for now: it lists the notes that qualify"
                        + " for a video and makes no video.");
    }

    @Test
    void aRefusedSelectionPrintsItsReportAndThrowsARefusal() {
        VideoReport refused = VideoReport.refused("t-r", "Required path is not set",
                "The property mb2e.vault.path is not set.", null, "blog-ready", "video-ready");
        String out = printed(() -> assertThatThrownBy(() -> command(refused).video(ShellContexts.of("video"), false, true))
                .isInstanceOf(ShellRefusal.class)
                .hasMessage("Required path is not set: The property mb2e.vault.path is not set."));
        assertThat(out).contains("Refused: Required path is not set", "Trace id: t-r");
        String json = printed(() -> assertThatThrownBy(() -> command(refused).video(ShellContexts.of("video"), true, true))
                .isInstanceOf(ShellRefusal.class));
        assertThat(json).startsWith("{\"outcome\":\"refused\"").contains("\"vaultPath\":null", "\"candidates\":[]");
    }

    @Test
    void aStrayWordIsRefused() {
        assertThatThrownBy(() -> command(PLANNED).video(ShellContexts.of("video", "note.md"), false, true))
                .isInstanceOf(ShellRefusal.class).hasMessageContaining("note.md");
    }
}
