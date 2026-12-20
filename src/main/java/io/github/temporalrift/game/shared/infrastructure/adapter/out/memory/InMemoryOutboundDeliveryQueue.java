package io.github.temporalrift.game.shared.infrastructure.adapter.out.memory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Retains committed in-memory outbound deliveries until the host accepts them, in commit order. */
@Component
@Profile("in-memory")
public class InMemoryOutboundDeliveryQueue implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(InMemoryOutboundDeliveryQueue.class);
    private static final long RETRY_DELAY_MILLIS = 1_000;

    private final Deque<Runnable> pending = new ArrayDeque<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("in-memory-outbound-retry").daemon().factory());
    private ScheduledFuture<?> retry;
    private long generation;

    /** Called at the transaction's place in commit order. The delivery must not re-enter the application. */
    public synchronized void enqueue(Runnable delivery) {
        pending.addLast(delivery);
        if (retry == null) {
            drain();
        }
    }

    public synchronized int pendingCount() {
        return pending.size();
    }

    private void drain() {
        while (!pending.isEmpty()) {
            try {
                pending.getFirst().run();
            } catch (RuntimeException ex) {
                log.warn("Simulation outbound delivery failed; retrying the pending record", ex);
                var scheduledGeneration = generation;
                retry = executor.schedule(
                        () -> retryPending(scheduledGeneration), RETRY_DELAY_MILLIS, TimeUnit.MILLISECONDS);
                return;
            }
            pending.removeFirst();
        }
    }

    private synchronized void retryPending(long scheduledGeneration) {
        if (scheduledGeneration != generation) {
            return;
        }
        retry = null;
        drain();
    }

    /** Drops pending deliveries when the execution is discarded. */
    public synchronized void discard() {
        generation++;
        if (retry != null) {
            retry.cancel(false);
            retry = null;
        }
        pending.clear();
    }

    @Override
    @PreDestroy
    public synchronized void close() {
        discard();
        executor.shutdownNow();
    }
}
