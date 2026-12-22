package io.github.temporalrift.game.scoring.infrastructure.adapter.out.kafka;

import static io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ERA_STANDINGS_UPDATED_EVENT_TYPE;

import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ObjectiveMarksBankedPayload;
import io.github.temporalrift.game.scoring.domain.placement.EraStandingsUpdated;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEventPublisher;

/** Publishes scoring events through the single durable {@code gameEvents} AsyncAPI channel. */
@Component
class ScoringEventPublisherAdapter implements ScoringEventPublisher {

    private final ScoringEventWireMapper mapper;
    private final OutboundIntegrationEventPublisher outboundEvents;

    @Autowired
    ScoringEventPublisherAdapter(
            ScoringEventWireMapper mapper,
            ApplicationEventPublisher applicationEventPublisher,
            ObjectMapper objectMapper,
            Validator validator) {
        this.mapper = mapper;
        this.outboundEvents = new OutboundIntegrationEventPublisher(applicationEventPublisher, objectMapper, validator);
    }

    ScoringEventPublisherAdapter(ScoringEventWireMapper mapper, OutboundIntegrationEventPublisher outboundEvents) {
        this.mapper = mapper;
        this.outboundEvents = outboundEvents;
    }

    @Override
    public void publish(DomainEventEnvelope<?> event) {
        switch (event.payload()) {
            case ObjectiveMarksBanked payload ->
                outboundEvents.publish(
                        "ObjectiveMarksBanked",
                        outboundEvents.toContract(payload, ObjectiveMarksBankedPayload.class),
                        event);
            case ScoresUpdated payload -> outboundEvents.publish("ScoresUpdated", mapper.toWire(payload), event);
            case EraStandingsUpdated payload ->
                outboundEvents.publish(ERA_STANDINGS_UPDATED_EVENT_TYPE, mapper.toWire(payload), event);
            default ->
                throw new IllegalArgumentException(
                        "Unsupported scoring event payload: " + event.payload().getClass());
        }
    }
}
