package io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka;

import java.util.LinkedHashMap;
import java.util.stream.Collectors;

import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Validator;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;

/** Publishes an outbound event for durable delivery by Spring Modulith. */
@Component
public class OutboundIntegrationEventPublisher {

    public static final String GAME_EVENTS_CHANNEL = "gameEvents";
    public static final String ROUND_RESOLUTION_CHANNEL = "roundResolution";
    public static final String ACTOR_ROUND_PLANS_CHANNEL = "actorRoundPlans";

    private final ApplicationEventPublisher applicationEventPublisher;
    private final ObjectMapper objectMapper;
    private final Validator validator;

    public OutboundIntegrationEventPublisher(
            ApplicationEventPublisher applicationEventPublisher, ObjectMapper objectMapper, Validator validator) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    /** Persists the event and relays it through the single channel-level outbound path. */
    public void publish(String eventType, Object payload, DomainEventEnvelope<?> envelope) {
        publishTo(GAME_EVENTS_CHANNEL, eventType, payload, envelope);
    }

    public <T> T toContract(Object source, Class<T> contract) {
        return objectMapper.convertValue(source, contract);
    }

    public void publishTo(String channel, String eventType, Object payload, DomainEventEnvelope<?> envelope) {
        validatePayload(eventType, payload);
        var headers = new LinkedHashMap<String, Object>();
        DomainEventHeaders.populate(headers, envelope, eventType);
        applicationEventPublisher.publishEvent(new OutboundIntegrationEvent(
                channel, eventType, envelope.gameId().toString(), objectMapper.valueToTree(payload), headers));
    }

    private void validatePayload(String eventType, Object payload) {
        var violations = validator.validate(payload);
        if (!violations.isEmpty()) {
            var details = violations.stream()
                    .map(v -> v.getPropertyPath() + " " + v.getMessage())
                    .sorted()
                    .collect(Collectors.joining("; "));
            throw new ConstraintViolationException(
                    "Invalid game event payload '" + eventType + "': " + details, violations);
        }
    }
}
