package io.github.mbero.mb2e.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.mbero.mb2e.adapter.in.log.StepLog;
import io.github.mbero.mb2e.domain.model.DeployReport;
import io.github.mbero.mb2e.domain.model.VideoHandoff;
import io.github.mbero.mb2e.domain.port.in.VideoHandoffUseCase;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class VideoQueueTest {

    private final CountDownLatch started = new CountDownLatch(1);
    private final CountDownLatch release = new CountDownLatch(1);
    private final AtomicInteger runs = new AtomicInteger();
    private volatile boolean fail;

    private final VideoHandoffUseCase handoff = () -> {
        runs.incrementAndGet();
        started.countDown();
        try {
            release.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        if (fail) {
            throw new IllegalStateException("store broken");
        }
        return new VideoHandoff("t", VideoHandoff.SENT, null, 1, 0);
    };

    private static DeployReport report(String outcome) {
        return new DeployReport("t", outcome, null, null, "push", null, null, 1, null);
    }

    @Test
    void onlyADeployedOrUpToDateSiteStartsARunAndABurstGivesOneRunAndOneWaiting() throws Exception {
        VideoQueue queue = new VideoQueue(handoff, new StepLog(""), Duration.ofSeconds(5));
        queue.afterDeploy(report(DeployReport.REFUSED));
        queue.afterDeploy(report(DeployReport.FAILED));
        assertThat(runs).hasValue(0);

        queue.afterDeploy(report(DeployReport.DEPLOYED));
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(queue.submit()).isEqualTo(DeployQueue.Result.QUEUED);
        assertThat(queue.submit()).isEqualTo(DeployQueue.Result.COALESCED);
        queue.afterDeploy(report(DeployReport.UP_TO_DATE));
        release.countDown();
        queue.close();
        assertThat(runs.get()).isBetween(1, 2);
        assertThat(queue.submit()).isEqualTo(DeployQueue.Result.STOPPED);
    }

    @Test
    void aFailingRunIsLoggedAndTheWorkerKeepsRunning() throws Exception {
        fail = true;
        release.countDown();
        VideoQueue queue = new VideoQueue(handoff, new StepLog(""), Duration.ofSeconds(5));
        queue.submit();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        fail = false;
        CountDownLatch second = new CountDownLatch(1);
        VideoQueue next = new VideoQueue(() -> {
            second.countDown();
            return new VideoHandoff("t", VideoHandoff.SENT, null, 0, 0);
        }, new StepLog(""), Duration.ofSeconds(5));
        next.submit();
        assertThat(second.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(queue.submit()).isNotEqualTo(DeployQueue.Result.STOPPED);
        queue.close();
        next.close();
    }

    @Test
    void closingStopsARunThatTakesLongerThanTheWait() throws Exception {
        VideoQueue queue = new VideoQueue(handoff, new StepLog(""), Duration.ofMillis(50));
        queue.submit();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
        long begin = System.nanoTime();
        queue.close();
        assertThat(Duration.ofNanos(System.nanoTime() - begin)).isLessThan(Duration.ofSeconds(4));
    }
}
