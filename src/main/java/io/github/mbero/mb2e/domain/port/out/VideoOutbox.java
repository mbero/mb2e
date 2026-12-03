package io.github.mbero.mb2e.domain.port.out;

import io.github.mbero.mb2e.domain.model.VideoSnapshot;

/** Hands a snapshot of the video candidates to the video engine. */
public interface VideoOutbox {

    /**
     * Sends the snapshot; it is delivered once it returns.
     *
     * @throws OutboxFailure when the queue cannot be reached or refuses the message
     */
    void send(VideoSnapshot snapshot);
}
