package io.github.temporalrift.game.scoring.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.scoring.EraPlacementCommand.PlacedSeat;
import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.scoring.domain.placement.EraStandingsUpdated;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.StandingsRulesPort;

class EraPlacementCommandHandlerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID C = UUID.fromString("00000000-0000-0000-0000-00000000000c");

    final Map<Integer, Map<UUID, Integer>> eraScores = new HashMap<>();
    final Map<Integer, List<EraStanding>> standings = new TreeMap<>();
    final List<DomainEventEnvelope<?>> published = new ArrayList<>();

    @Test
    void underTotalNothingIsPlacedOrPublished() {
        eraScores.put(1, Map.of(A, 3));

        assertThat(handler(StandingsFormat.TOTAL).place(GAME_ID, 1, Set.of())).isEmpty();
        assertThat(standings).isEmpty();
        assertThat(published).isEmpty();
    }

    @Test
    void placesTheEraStoresItAndPublishesTheStandings() {
        eraScores.put(1, Map.of(A, 6, B, 3, C, 0));

        var placed = handler(StandingsFormat.ERA_PLACEMENT).place(GAME_ID, 1, Set.of());

        assertThat(placed)
                .extracting(PlacedSeat::playerId, PlacedSeat::eligible, PlacedSeat::matchPoints)
                .containsExactly(
                        tuple(A, true, MatchPoints.of(2)),
                        tuple(B, true, MatchPoints.of(1)),
                        tuple(C, false, MatchPoints.ZERO));
        assertThat(standings).containsKey(1);
        assertThat(published)
                .singleElement()
                .satisfies(envelope -> assertThat(envelope.payload())
                        .isEqualTo(new EraStandingsUpdated(GAME_ID, 1, standings.get(1))));
    }

    @Test
    void aRedeliveredPlacementReturnsTheStoredStandingsWithoutPublishingAgain() {
        eraScores.put(1, Map.of(A, 6, B, 3, C, 1));
        var handler = handler(StandingsFormat.ERA_PLACEMENT);
        var first = handler.place(GAME_ID, 1, Set.of());
        eraScores.put(1, Map.of(A, 0, B, 0, C, 9));

        var again = handler.place(GAME_ID, 1, Set.of());

        assertThat(again).isEqualTo(first);
        assertThat(published).hasSize(1);
    }

    @Test
    void anAbandonedSeatIsIneligibleAndMatchPointsCarryFromTheEarlierEra() {
        eraScores.put(1, Map.of(A, 6, B, 3, C, 1));
        eraScores.put(2, Map.of(A, 1, B, 5, C, 2));
        var handler = handler(StandingsFormat.ERA_PLACEMENT);
        handler.place(GAME_ID, 1, Set.of());

        var placed = handler.place(GAME_ID, 2, Set.of(B));

        assertThat(placed)
                .extracting(PlacedSeat::playerId, PlacedSeat::eligible, PlacedSeat::matchPoints)
                .containsExactly(
                        tuple(A, true, MatchPoints.of(3)),
                        tuple(B, false, MatchPoints.of(1)),
                        tuple(C, true, MatchPoints.of(2)));
    }

    private EraPlacementCommandHandler handler(StandingsFormat format) {
        StandingsRulesPort rules = new StandingsRulesPort() {
            @Override
            public StandingsFormat format() {
                return format;
            }

            @Override
            public List<Integer> placementAwards() {
                return List.of(2, 1);
            }
        };
        EraScoreRepository scores = new EraScoreRepository() {
            @Override
            public void recordAll(UUID gameId, int eraNumber, Map<UUID, Integer> scoresByPlayer) {
                eraScores.put(eraNumber, scoresByPlayer);
            }

            @Override
            public Map<UUID, Integer> findEraScores(UUID gameId, int eraNumber) {
                return eraScores.getOrDefault(eraNumber, Map.of());
            }
        };
        EraStandingRepository standingRepository = new EraStandingRepository() {
            @Override
            public List<EraStanding> findEra(UUID gameId, int eraNumber) {
                return standings.getOrDefault(eraNumber, List.of());
            }

            @Override
            public Map<Integer, List<EraStanding>> findAll(UUID gameId) {
                return new TreeMap<>(standings);
            }

            @Override
            public void saveEra(UUID gameId, int eraNumber, List<EraStanding> eraStandings) {
                standings.put(eraNumber, eraStandings);
            }
        };
        var players = mock(ScoringPlayerRepository.class);
        given(players.seatNumbers(GAME_ID)).willReturn(Map.of(A, 1, B, 2, C, 3));
        return new EraPlacementCommandHandler(
                rules,
                scores,
                standingRepository,
                players,
                published::add,
                Clock.fixed(Instant.parse("2026-12-03T00:00:00Z"), ZoneOffset.UTC));
    }
}
