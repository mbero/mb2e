package io.github.mbero.mb2e.domain.port.out;

/** The video queue cannot be reached or refused a message. */
public class OutboxFailure extends RuntimeException {

    public OutboxFailure(String message, Throwable cause) {
        super(message, cause);
    }
}
