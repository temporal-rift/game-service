package io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka;

import org.springframework.kafka.support.KafkaNull;
import org.springframework.messaging.Message;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;

/**
 * Reads a raw {@code Message} body into a target payload type.
 *
 * <p>With a {@code Message<Object>} listener parameter, Spring Kafka's message converter has no concrete target
 * type to convert the body to, so {@code message.getPayload()} stays the undeserialized {@code byte[]} record value
 * at runtime — {@code ObjectMapper#convertValue} on a {@code byte[]} source treats it as base64-encoded binary, not
 * JSON text, and fails. Real records need {@code readValue}; already-typed payloads (built directly as a record via
 * {@code MessageBuilder}) need {@code convertValue}.
 */
public final class MessagePayloads {

    private MessagePayloads() {}

    /**
     * A record published with a null value converts to {@link KafkaNull}, never to a null payload — Spring's
     * {@code Message} forbids one — so {@code getPayload() == null} is dead code, not an empty-body guard.
     */
    public static boolean isEmpty(Message<?> message) {
        return message.getPayload() instanceof KafkaNull;
    }

    /** All consumers must reject incomplete closure evidence before claiming the delivery. */
    public static EraResolutionCompletedPayload readEraClosure(ObjectMapper mapper, Message<?> message) {
        var closure = read(mapper, message, EraResolutionCompletedPayload.class);
        if (closure.actionFactEventIds() == null
                || closure.mimicCopyEventIds() == null
                || closure.chainFactEventIds() == null
                || closure.objectiveEvaluations() == null
                || closure.terminalResolutions() == null) {
            throw new IllegalArgumentException("Era closure requires all evidence lists");
        }
        return closure;
    }

    public static <T> T read(ObjectMapper objectMapper, Message<?> message, Class<T> type) {
        var payload = message.getPayload();
        return payload instanceof byte[] bytes
                ? objectMapper.readValue(bytes, type)
                : objectMapper.convertValue(payload, type);
    }
}
