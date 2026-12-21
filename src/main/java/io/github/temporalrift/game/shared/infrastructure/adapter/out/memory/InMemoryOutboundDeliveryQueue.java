package io.github.temporalrift.game.shared.infrastructure.adapter.out.memory;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/** Retains committed outbound deliveries until the host accepts them, in commit order within each topic. */
@Component
@Profile("in-memory")
public class InMemoryOutboundDeliveryQueue implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(InMemoryOutboundDeliveryQueue.class);
    private static final long RETRY_DELAY_MILLIS = 1_000;

    private final Map<String, TopicQueue> topics = new HashMap<>();
    private final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor(
            Thread.ofPlatform().name("in-memory-outbound-retry").daemon().factory());

    /** Called at the transaction's place in commit order. The delivery must not re-enter the application. */
    public synchronized void enqueue(String topic, Runnable delivery) {
        var queue = topics.computeIfAbsent(topic, _ -> new TopicQueue());
        queue.pending.addLast(delivery);
        if (queue.retry == null) {
            drain(topic, queue);
        }
    }

    public synchronized int pendingCount() {
        return topics.values().stream().mapToInt(queue -> queue.pending.size()).sum();
    }

    private void drain(String topic, TopicQueue queue) {
        while (!queue.pending.isEmpty()) {
            try {
                queue.pending.getFirst().run();
            } catch (RuntimeException ex) {
                log.warn("Simulation outbound delivery failed on topic {}; retrying the pending record", topic, ex);
                queue.retry =
                        executor.schedule(() -> retryPending(topic, queue), RETRY_DELAY_MILLIS, TimeUnit.MILLISECONDS);
                return;
            }
            queue.pending.removeFirst();
        }
        topics.remove(topic);
    }

    private synchronized void retryPending(String topic, TopicQueue queue) {
        if (topics.get(topic) != queue) {
            return;
        }
        queue.retry = null;
        drain(topic, queue);
    }

    /** Drops pending deliveries when the execution is discarded. */
    public synchronized void discard() {
        topics.values().forEach(TopicQueue::cancelRetry);
        topics.clear();
    }

    @Override
    @PreDestroy
    public synchronized void close() {
        discard();
        executor.shutdownNow();
    }

    private static final class TopicQueue {
        private final Deque<Runnable> pending = new ArrayDeque<>();
        private ScheduledFuture<?> retry;

        private void cancelRetry() {
            if (retry != null) {
                retry.cancel(false);
            }
        }
    }
}
