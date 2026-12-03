package io.github.mbero.mb2e.adapter.in.shell;

import io.github.mbero.mb2e.adapter.in.log.StepLog;
import io.github.mbero.mb2e.domain.model.VideoReport;
import io.github.mbero.mb2e.domain.port.in.VideoUseCase;
import org.springframework.shell.command.CommandContext;
import org.springframework.shell.command.annotation.Command;
import org.springframework.shell.command.annotation.Option;

/**
 * Shell command {@code video --dry-run [--json]} that lists the notes that qualify for a video
 * and the notes that do not, with the reason. It writes nothing and makes no video.
 */
@Command
public class VideoCommand {

    static final String DRY_RUN_ONLY = "The command 'video' works only with --dry-run for now: it lists the notes"
            + " that qualify for a video and makes no video.";

    private final VideoUseCase video;
    private final StepLog log;

    public VideoCommand(VideoUseCase video, StepLog log) {
        this.video = video;
        this.log = log;
    }

    @Command(command = "video", description = "With --dry-run: list the notes that qualify for a video; writes nothing")
    public String video(CommandContext context,
            @Option(longNames = "json", defaultValue = "false") boolean json,
            @Option(longNames = "dry-run", defaultValue = "false") boolean dryRun) {
        ShellRefusal.refuseWords(context);
        if (!dryRun) {
            throw new ShellRefusal(DRY_RUN_ONLY);
        }
        VideoReport report = log.guarded("video", video::plan);
        log.video(report);
        if (report.isRefused()) {
            ShellRefusal.printRefusal(json, ReportJson.of(report), report.title(), report.detail(),
                    report.traceId());
            throw new ShellRefusal(report.title() + ": " + report.detail());
        }
        return json ? ReportJson.of(report) : human(report);
    }

    static String human(VideoReport report) {
        String nl = System.lineSeparator();
        StringBuilder out = new StringBuilder("[dry run] nothing is written anywhere").append(nl)
                .append("Vault:               ").append(report.vaultPath()).append(nl)
                .append("Tags:                ").append(report.siteTag()).append(" + ").append(report.videoTag())
                .append(nl)
                .append("Notes scanned:       ").append(report.scannedCount()).append(nl)
                .append("Candidates:          ").append(report.candidates().size()).append(nl);
        report.candidates().forEach(c -> out.append("  ").append(c.note()).append("  revision ").append(c.revision())
                .append(", lang ").append(shown(c.lang())).append(", length ").append(shown(c.length()))
                .append(", voice ").append(shown(c.voice())).append(nl));
        out.append("Rejected:            ").append(report.rejected().size()).append(nl);
        report.rejected().forEach(r -> out.append("  ").append(r.note()).append("  ").append(r.reason()).append(nl));
        return out.append("Trace id: ").append(report.traceId()).toString();
    }

    private static String shown(String setting) {
        return setting.isEmpty() ? "-" : setting;
    }
}
