package io.github.temporalrift.game.scoring.infrastructure.adapter.out.kafka;

import org.springframework.stereotype.Component;

import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ObjectiveMarksBankedPayload;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEventPublisher;

/** Publishes scoring events through the single durable {@code gameEvents} AsyncAPI channel. */
@Component
class ScoringEventPublisherAdapter implements ScoringEventPublisher {

    private final OutboundIntegrationEventPublisher outboundEvents;

    ScoringEventPublisherAdapter(OutboundIntegrationEventPublisher outboundEvents) {
        this.outboundEvents = outboundEvents;
    }

    @Override
    public void publish(DomainEventEnvelope<ObjectiveMarksBanked> event) {
        outboundEvents.publish(
                "ObjectiveMarksBanked",
                outboundEvents.toContract(event.payload(), ObjectiveMarksBankedPayload.class),
                event);
    }
}
