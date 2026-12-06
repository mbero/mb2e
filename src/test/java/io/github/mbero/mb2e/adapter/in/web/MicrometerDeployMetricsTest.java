package io.github.mbero.mb2e.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mbero.mb2e.adapter.in.log.StepLog;
import io.github.mbero.mb2e.domain.model.DeployReport;
import io.github.mbero.mb2e.domain.model.Deployment;
import io.github.mbero.mb2e.domain.port.out.DeploymentHistory;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class MicrometerDeployMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();

    @Test
    void aRunGivesTheRunTheWaitAndTheLatencyTaggedWithItsOutcome() {
        new MicrometerDeployMetrics(registry).finished("deployed", Duration.ofSeconds(2), Duration.ofSeconds(10));
        assertThat(seconds("mb2e.deploy.run", "deployed")).isEqualTo(10.0);
        assertThat(seconds("mb2e.deploy.wait", "deployed")).isEqualTo(2.0);
        assertThat(seconds("mb2e.deploy.latency", "deployed")).isEqualTo(12.0);
    }

    @Test
    void theQueueGaugeIsZeroForAnIdleWorker() throws Exception {
        DeploymentHistory history = new DeploymentHistory() {
            @Override
            public void record(Deployment deployment) {
            }

            @Override
            public List<Deployment> newest(int limit) {
                return List.of();
            }
        };
        DeployQueue queue = new DeployQueue(reason -> new DeployReport("t", DeployReport.UP_TO_DATE, null, null,
                reason, null, null, 1, null), history, new StepLog(""), Duration.ofSeconds(1));
        MicrometerDeployMetrics.bindState(registry, queue);
        assertThat(registry.get("mb2e.deploy.queue.state").gauge().value()).isZero();
        queue.destroy();
    }

    private double seconds(String name, String outcome) {
        return registry.get(name).tag("outcome", outcome).timer().totalTime(TimeUnit.SECONDS);
    }
}
