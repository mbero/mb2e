package io.github.mbero.mb2e.adapter.in.web;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.time.Duration;

/**
 * Publishes the deployment runs as Micrometer timers: the run time, the wait in the queue and the time from
 * the trigger to the end, each with the outcome as a tag and fixed buckets for percentiles.
 */
public final class MicrometerDeployMetrics implements DeployMetrics {

    private static final Duration[] BUCKETS = {Duration.ofSeconds(5), Duration.ofSeconds(10),
        Duration.ofSeconds(20), Duration.ofSeconds(30), Duration.ofMinutes(1), Duration.ofMinutes(2),
        Duration.ofMinutes(5)};

    private final MeterRegistry registry;

    public MicrometerDeployMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    /** Publishes the state of the queue as a gauge: 0 idle, 1 running, 2 a run waits. */
    public static void bindState(MeterRegistry registry, DeployQueue queue) {
        Gauge.builder("mb2e.deploy.queue.state", queue, q -> q.state().ordinal())
                .description("Deployment worker: 0 idle, 1 running, 2 a run waits")
                .register(registry);
    }

    @Override
    public void finished(String outcome, Duration waited, Duration ran) {
        timer("mb2e.deploy.run", "Time of one deployment run", outcome).record(ran);
        timer("mb2e.deploy.wait", "Time from the first trigger to the start of the run", outcome).record(waited);
        timer("mb2e.deploy.latency", "Time from the first trigger to the end of the run", outcome)
                .record(waited.plus(ran));
    }

    private Timer timer(String name, String description, String outcome) {
        return Timer.builder(name).description(description).tag("outcome", outcome)
                .serviceLevelObjectives(BUCKETS).register(registry);
    }
}
