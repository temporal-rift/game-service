package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.RoundResolutionSettledPayload;
import io.github.temporalrift.game.session.application.saga.RoundResolutionSettledApplicationEvent;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.MessagePayloads;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.TimelineEventEnvelope;

@Component
public class RoundResolutionSettledKafkaConsumer {

    private static final String EVENT_TYPE = GeneratedChannelContract.ROUND_RESOLUTION_SETTLED_EVENT_TYPE;
    private static final String CONSUMER = "session.round-resolution-settled";

    private final TimelineEventClaim eventClaim;
    private final ApplicationEventPublisher applicationEvents;
    private final ObjectMapper objectMapper;
    private final ObjectiveTimelineIngress objectives;

    RoundResolutionSettledKafkaConsumer(
            ProcessedEventRepository processedEvents,
            ApplicationEventPublisher applicationEvents,
            ObjectMapper objectMapper,
            ObjectiveTimelineIngress objectives) {
        this.objectives = objectives;
        this.eventClaim = new TimelineEventClaim(processedEvents, EVENT_TYPE, CONSUMER);
        this.applicationEvents = applicationEvents;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "timeline.events", groupId = "game-service.session.round-resolution-settled")
    @Transactional(propagation = REQUIRES_NEW)
    public void handle(Message<Object> message) {
        var envelope = TimelineEventEnvelope.from(message);
        if (!EVENT_TYPE.equals(envelope.eventType())) {
            objectives.accept(envelope, message);
            return;
        }
        if (!eventClaim.tryClaim(envelope, message)) {
            return;
        }
        var payload = MessagePayloads.read(objectMapper, message, RoundResolutionSettledPayload.class);
        if (payload.gameId() == null
                || payload.eraNumber() < 1
                || payload.roundNumber() < 1
                || payload.roundNumber() > 3
                || payload.actionMode() == null
                || !ActionMode.TWO_SLOT.name().equals(payload.actionMode().name())) {
            throw new IllegalArgumentException("Round settlement acknowledgement has an invalid coordinate or mode");
        }
        if (envelope.matchesGameId(payload.gameId())) {
            applicationEvents.publishEvent(new RoundResolutionSettledApplicationEvent(
                    payload.gameId(), payload.eraNumber(), payload.roundNumber()));
        }
    }
}
