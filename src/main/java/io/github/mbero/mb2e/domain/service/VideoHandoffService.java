package io.github.mbero.mb2e.domain.service;

import io.github.mbero.mb2e.domain.model.VideoHandoff;
import io.github.mbero.mb2e.domain.model.VideoReport;
import io.github.mbero.mb2e.domain.model.VideoSnapshot;
import io.github.mbero.mb2e.domain.port.in.VideoHandoffUseCase;
import io.github.mbero.mb2e.domain.port.in.VideoUseCase;
import io.github.mbero.mb2e.domain.port.out.OutboxFailure;
import io.github.mbero.mb2e.domain.port.out.StoreFailure;
import io.github.mbero.mb2e.domain.port.out.VaultReader;
import io.github.mbero.mb2e.domain.port.out.VideoOutbox;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds one snapshot of the video candidates and sends it. Only a candidate carries text, the text below its
 * front matter; a rejected note carries its reason only. A note that cannot be read stops the whole snapshot,
 * because the video engine would take a missing note for a withdrawn one.
 */
public class VideoHandoffService implements VideoHandoffUseCase {

    private final VideoUseCase selection;
    private final VaultReader vault;
    private final VideoOutbox outbox;

    public VideoHandoffService(VideoUseCase selection, VaultReader vault, VideoOutbox outbox) {
        this.selection = selection;
        this.vault = vault;
        this.outbox = outbox;
    }

    @Override
    public VideoHandoff handOff() {
        VideoReport plan = selection.plan();
        if (plan.isRefused()) {
            return new VideoHandoff(plan.traceId(), VideoHandoff.REFUSED, plan.title() + ": " + plan.detail(), 0, 0);
        }
        List<VideoSnapshot.Candidate> candidates = new ArrayList<>();
        try {
            for (VideoReport.Candidate candidate : plan.candidates()) {
                candidates.add(new VideoSnapshot.Candidate(candidate.note(), candidate.revision(), candidate.lang(),
                        candidate.length(), candidate.voice(), text(candidate.note())));
            }
            outbox.send(new VideoSnapshot(VideoSnapshot.SCHEMA_VERSION, plan.traceId(), plan.siteTag(),
                    plan.videoTag(), candidates, plan.rejected().stream()
                            .map(rejection -> new VideoSnapshot.Rejection(rejection.note(), rejection.reason()))
                            .toList()));
        } catch (StoreFailure | OutboxFailure failure) {
            return new VideoHandoff(plan.traceId(), VideoHandoff.FAILED, failure.getMessage(), 0, 0);
        }
        return new VideoHandoff(plan.traceId(), VideoHandoff.SENT, null, candidates.size(), plan.rejected().size());
    }

    private String text(String note) {
        String raw = Selection.normalise(new String(vault.readFile(note), StandardCharsets.UTF_8));
        return FrontMatter.parse(raw).body().strip();
    }
}
