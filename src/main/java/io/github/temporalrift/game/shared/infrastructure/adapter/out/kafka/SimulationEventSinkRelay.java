package io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryOutboundDeliveryQueue;

/**
 * Hands durably registered game events to the host sink instead of Kafka, as JDK-only records. Each record is handed
 * over at its transaction's place in the database's commit order, once its writes are visible, so records leave in
 * commit order as one partition would carry them, whichever threads commit. Failed deliveries remain queued for retry.
 * The sink must return quickly and must not re-enter the application on the calling thread.
 */
@Component
@Profile("in-memory")
class SimulationEventSinkRelay {

    private static final String TOPIC = "game.events";

    private final Consumer<Map<String, Object>> sink;
    private final ObjectMapper objectMapper;
    private final InMemoryDatabase database;
    private final InMemoryOutboundDeliveryQueue deliveries;

    SimulationEventSinkRelay(
            @Qualifier("simulationEventSink") Consumer<Map<String, Object>> sink,
            ObjectMapper objectMapper,
            InMemoryDatabase database,
            InMemoryOutboundDeliveryQueue deliveries) {
        this.sink = sink;
        this.objectMapper = objectMapper;
        this.database = database;
        this.deliveries = deliveries;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void relay(OutboundIntegrationEvent event) {
        var topic = switch (event.channel()) {
            case OutboundIntegrationEventPublisher.GAME_EVENTS_CHANNEL -> TOPIC;
            case OutboundIntegrationEventPublisher.ROUND_RESOLUTION_CHANNEL -> "game.round-resolution";
            case OutboundIntegrationEventPublisher.ACTOR_ROUND_PLANS_CHANNEL -> "game.actor-round-plans";
            default -> throw new IllegalArgumentException("Unsupported outbound AsyncAPI channel: " + event.channel());
        };
        var message = new LinkedHashMap<String, Object>();
        message.put("topic", topic);
        message.put("key", event.key());
        message.put("headers", GameEventHeaders.of(event));
        message.put("payload", objectMapper.writeValueAsBytes(event.payload()));
        database.onCommit(() -> deliveries.enqueue(() -> sink.accept(message)));
    }
}
