package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository.RosterSeat;
import io.github.temporalrift.game.shared.domain.model.Faction;

@ExtendWith(MockitoExtension.class)
class ScoringReadRepositoryAdapterTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID PLAYER_2 = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Mock
    ScoringPlayerJpaRepository playerJpaRepository;

    @Mock
    ScoringContextPlayerJpaRepository factions;

    @Test
    void objectiveRosterUsesOriginalSeatOrder() {
        var first = playerEntity(PLAYER_2, "Bo");
        first.setSeatNumber(1);
        var second = playerEntity(PLAYER_1, "Ada");
        second.setSeatNumber(2);
        var assignment = new ScoringContextPlayerJpaEntity();
        assignment.setPlayerId(PLAYER_2);
        assignment.setFaction(Faction.ERASERS.name());
        given(factions.findAllByGameId(GAME_ID)).willReturn(List.of(assignment));
        given(playerJpaRepository.findAllByGameId(GAME_ID)).willReturn(List.of(second, first));
        assertThat(adapter.objectiveRoster(GAME_ID))
                .containsExactly(
                        new RosterSeat(PLAYER_2, "Bo", Faction.ERASERS), new RosterSeat(PLAYER_1, "Ada", null));
    }

    @InjectMocks
    ScoringReadRepositoryAdapter adapter;

    private static ScoringPlayerJpaEntity playerEntity(UUID playerId, String playerName) {
        var entity = new ScoringPlayerJpaEntity();
        entity.setId(UUID.randomUUID());
        entity.setGameId(GAME_ID);
        entity.setPlayerId(playerId);
        entity.setPlayerName(playerName);
        return entity;
    }
}
