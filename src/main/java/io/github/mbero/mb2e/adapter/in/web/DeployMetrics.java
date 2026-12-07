package io.github.mbero.mb2e.adapter.in.web;

import java.time.Duration;

/** Receives the timing of each finished deployment run; a failure here never fails the run. */
@FunctionalInterface
public interface DeployMetrics {

    /** Records nothing. */
    DeployMetrics NONE = (outcome, waited, ran) -> {
    };

    /**
     * Records one finished run.
     *
     * @param outcome the outcome of the report, for example {@code deployed} or {@code failed}
     * @param waited the time from the first trigger of the run to its start
     * @param ran the time from the start of the run to its end
     */
    void finished(String outcome, Duration waited, Duration ran);
}
