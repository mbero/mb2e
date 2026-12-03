package io.github.mbero.mb2e.domain.port.in;

import io.github.mbero.mb2e.domain.model.VideoHandoff;

/** Sends every current video candidate of the vault, with its text, to the video engine. */
public interface VideoHandoffUseCase {

    VideoHandoff handOff();
}
