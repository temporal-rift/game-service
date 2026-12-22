package io.github.temporalrift.game.shared.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@PersistenceIntegrationTest
class GameEraLimitProjectionIT {
    @Autowired
    GameEditionRepository editions;

    @ParameterizedTest
    @ValueSource(ints = {4, 6})
    void replayAndReloadKeepTheEditionOnlyForGamesThatPinnedIt(int configuredLimit) {
        var defaults = mock(GameRulesPort.class);
        when(defaults.maxEras()).thenReturn(configuredLimit);
        var projection = new GameEraLimitProjection(editions, defaults);
        var objective = started(ObjectiveMarkRules.FIVE_ERAS);
        var legacy = started(null);
        projection.onGameStarted(objective);
        projection.onGameStarted(legacy);
        projection.onGameStarted(objective);

        var recovered = new GameEraLimitProjection(editions, defaults);
        assertThat(recovered.maxEras(objective.gameId())).isEqualTo(5);
        assertThat(recovered.maxEras(legacy.gameId())).isEqualTo(configuredLimit);
    }

    private static GameStarted started(ObjectiveMarkRules edition) {
        return new GameStarted(
                UUID.randomUUID(),
                UUID.randomUUID(),
                List.of(),
                3,
                30,
                GameStarted.VictoryRules.of(StandingsFormat.TOTAL, List.of(), false, 20),
                ActionMode.TWO_SLOT,
                edition);
    }
}
