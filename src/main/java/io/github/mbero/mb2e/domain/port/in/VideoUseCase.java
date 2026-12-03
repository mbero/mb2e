package io.github.mbero.mb2e.domain.port.in;

import io.github.mbero.mb2e.domain.model.VideoReport;

/** Use case that decides which notes of the vault qualify for a video; it writes nothing. */
public interface VideoUseCase {

    /** Lists the candidates and the rejected notes; a refusal is returned as a report, never thrown. */
    VideoReport plan();
}
