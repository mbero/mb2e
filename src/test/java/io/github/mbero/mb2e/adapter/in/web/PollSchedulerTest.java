package io.github.mbero.mb2e.adapter.in.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class PollSchedulerTest {

    private final List<String> reasons = new CopyOnWriteArrayList<>();
    private final CountDownLatch twice = new CountDownLatch(2);
    private final DeployTrigger trigger = reason -> {
        reasons.add(reason);
        twice.countDown();
        return DeployQueue.Result.QUEUED;
    };

    @Test
    void itTriggersAPollAfterEachIntervalAndNotAtOnce() throws Exception {
        PollScheduler scheduler = new PollScheduler(trigger, Duration.ofMillis(300));
        try {
            assertThat(reasons).isEmpty();
            assertThat(twice.await(5, TimeUnit.SECONDS)).isTrue();
            assertThat(reasons).allMatch("poll"::equals);
        } finally {
            scheduler.destroy();
        }
    }

    @Test
    void afterDestroyNoMorePollIsTriggered() throws Exception {
        PollScheduler scheduler = new PollScheduler(trigger, Duration.ofMillis(50));
        assertThat(twice.await(5, TimeUnit.SECONDS)).isTrue();
        scheduler.destroy();
        Thread.sleep(100);
        int stopped = reasons.size();
        Thread.sleep(200);
        assertThat(reasons).hasSize(stopped);
    }
}
