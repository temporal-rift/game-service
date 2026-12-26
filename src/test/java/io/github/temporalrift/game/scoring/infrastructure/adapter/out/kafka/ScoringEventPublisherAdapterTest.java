package io.github.temporalrift.game.scoring.infrastructure.adapter.out.kafka;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ObjectiveMarksBankedPayload;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ScoringEventPublisherAdapterTest {

    @Mock
    OutboundIntegrationEventPublisher outboundEvents;

    @Test
    void publishesOnlyTheBankedSnapshot() {
        var adapter = new ScoringEventPublisherAdapter(outboundEvents);
        var gameId = UUID.randomUUID();
        var payload =
                new ObjectiveMarksBanked(gameId, 1, List.of(new ObjectiveMarksBanked.Mark(UUID.randomUUID(), 1, 1)));
        var event = DomainEventEnvelope.create(UUID.randomUUID(), "Scoring", gameId, 2, payload, Clock.systemUTC());
        var wire = org.mockito.Mockito.mock(ObjectiveMarksBankedPayload.class);
        given(outboundEvents.toContract(payload, ObjectiveMarksBankedPayload.class))
                .willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish("ObjectiveMarksBanked", wire, event);
    }
}
