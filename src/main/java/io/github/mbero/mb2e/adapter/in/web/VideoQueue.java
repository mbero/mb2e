package io.github.mbero.mb2e.adapter.in.web;

import io.github.mbero.mb2e.adapter.in.log.StepLog;
import io.github.mbero.mb2e.domain.model.DeployReport;
import io.github.mbero.mb2e.domain.port.in.VideoHandoffUseCase;
import java.time.Duration;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Hands the video candidates to the video engine on its own worker thread with one waiting slot, apart from the
 * deploy queue. Each run reads the vault again, so one waiting run covers every later trigger.
 */
public class VideoQueue implements AutoCloseable {

    private final VideoHandoffUseCase handoff;
    private final StepLog log;
    private final Duration shutdownWait;
    private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(1), runnable -> {
                Thread thread = new Thread(runnable, "mb2e-video");
                thread.setDaemon(true);
                return thread;
            }, new ThreadPoolExecutor.AbortPolicy());

    public VideoQueue(VideoHandoffUseCase handoff, StepLog log, Duration shutdownWait) {
        this.handoff = handoff;
        this.log = log;
        this.shutdownWait = shutdownWait;
    }

    /** Queues a run after a deployment that left the site deployed or up to date; any other outcome is ignored. */
    public void afterDeploy(DeployReport report) {
        if (DeployReport.DEPLOYED.equals(report.outcome()) || DeployReport.UP_TO_DATE.equals(report.outcome())) {
            submit();
        }
    }

    /** Queues one run; returns {@link DeployQueue.Result} as the deploy queue does, and never blocks. */
    public DeployQueue.Result submit() {
        if (executor.isShutdown()) {
            return DeployQueue.Result.STOPPED;
        }
        try {
            executor.execute(this::run);
            return DeployQueue.Result.QUEUED;
        } catch (RejectedExecutionException rejected) {
            return executor.isShutdown() ? DeployQueue.Result.STOPPED : DeployQueue.Result.COALESCED;
        }
    }

    private void run() {
        try {
            log.videoHandoff(handoff.handOff());
        } catch (RuntimeException failure) {
            log.failure("video-handoff", failure);
        }
    }

    /**
     * Drops the waiting run and stops the worker after a short wait; the next successful deployment sends a full
     * snapshot again, so nothing is lost for good.
     */
    @Override
    public void close() throws InterruptedException {
        executor.shutdown();
        executor.getQueue().clear();
        if (!executor.awaitTermination(shutdownWait.toMillis(), TimeUnit.MILLISECONDS)) {
            executor.shutdownNow();
        }
    }
}
