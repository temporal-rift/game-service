package io.github.temporalrift.game.scoring.infrastructure.adapter.out.kafka;

import static io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ERA_STANDINGS_UPDATED_EVENT_TYPE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;

import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract;
import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.scoring.domain.placement.EraStandingsUpdated;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEventPublisher;

class EraStandingsUpdatedWireTest {

    final ScoringEventWireMapper mapper = Mappers.getMapper(ScoringEventWireMapper.class);

    @Test
    void mapsEveryStandingWithExactMatchPoints() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var event = new EraStandingsUpdated(
                gameId,
                2,
                List.of(new EraStanding(playerId, 1, 3, true, new MatchPoints(1, 4), new MatchPoints(7, 12))));

        var wire = mapper.toWire(event);

        assertThat(wire.gameId()).isEqualTo(gameId);
        assertThat(wire.eraNumber()).isEqualTo(2);
        assertThat(wire.standings())
                .containsExactly(new GeneratedChannelContract.EraStanding(
                        playerId,
                        3,
                        true,
                        new GeneratedChannelContract.MatchPoints(1, 4),
                        new GeneratedChannelContract.MatchPoints(7, 12)));
    }

    @Test
    void publishesUnderTheEraStandingsUpdatedType() {
        var outbound = mock(OutboundIntegrationEventPublisher.class);
        var adapter = new ScoringEventPublisherAdapter(mapper, outbound);
        var gameId = UUID.randomUUID();
        var envelope = DomainEventEnvelope.create(
                gameId, "Scoring", gameId, 1, new EraStandingsUpdated(gameId, 1, List.of()), Clock.systemUTC());

        adapter.publish(envelope);

        then(outbound).should().publish(eq(ERA_STANDINGS_UPDATED_EVENT_TYPE), any(), eq(envelope));
    }
}
