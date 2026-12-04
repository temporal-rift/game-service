package io.github.temporalrift.game.scoring.application.listener;

import static org.mockito.BDDMockito.then;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.scoring.domain.placement.GameStandingsRules;
import io.github.temporalrift.game.scoring.domain.port.out.GameStandingsRulesRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

@ExtendWith(MockitoExtension.class)
class ScoringReadProjectionEventListenerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();

    @Mock
    ScoringPlayerRepository playerRepository;

    @Mock
    GameStandingsRulesRepository standingsRulesRepository;

    @InjectMocks
    ScoringReadProjectionEventListener listener;

    @Test
    @DisplayName("GameStarted — projects every roster name and its seat, from 1 in roster order")
    void onGameStarted_upsertsEveryRosterNameAndSeat() {
        var other = UUID.randomUUID();

        listener.onGameStarted(new GameStarted(
                GAME_ID,
                LOBBY_ID,
                List.of(new GameStarted.Player(PLAYER_ID, "Ada"), new GameStarted.Player(other, "Ben")),
                2,
                30,
                20,
                GameStarted.VictoryRules.of(StandingsFormat.TOTAL, List.of(2, 1), true, 20)));

        then(playerRepository).should().upsertPlayer(GAME_ID, PLAYER_ID, "Ada", 1);
        then(playerRepository).should().upsertPlayer(GAME_ID, other, "Ben", 2);
        then(standingsRulesRepository).should().recordIfAbsent(GAME_ID, GameStandingsRules.TOTAL);
    }

    @Test
    @DisplayName("GameStarted — keeps the era placement rules the game started with")
    void onGameStarted_recordsTheGamesStandingsRules() {
        listener.onGameStarted(new GameStarted(
                GAME_ID,
                LOBBY_ID,
                List.of(new GameStarted.Player(PLAYER_ID, "Ada")),
                2,
                30,
                20,
                GameStarted.VictoryRules.of(StandingsFormat.ERA_PLACEMENT, List.of(3, 1), false, 20)));

        then(standingsRulesRepository)
                .should()
                .recordIfAbsent(GAME_ID, new GameStandingsRules(StandingsFormat.ERA_PLACEMENT, List.of(3, 1)));
    }
}
