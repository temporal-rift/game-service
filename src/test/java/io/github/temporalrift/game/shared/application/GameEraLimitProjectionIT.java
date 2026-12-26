package io.github.temporalrift.game.shared.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;

@PersistenceIntegrationTest
class GameEraLimitProjectionIT {
    @Autowired
    GameEditionRepository editions;

    @Test
    void replayAndReloadRequireThePinnedEdition() {
        var projection = new GameEraLimitProjection(editions);
        var objective = started(ObjectiveMarkRules.FIVE_ERAS);
        projection.onGameStarted(objective);
        projection.onGameStarted(objective);

        var recovered = new GameEraLimitProjection(editions);
        assertThat(recovered.maxEras(objective.gameId())).isEqualTo(5);
        assertThatExceptionOfType(java.util.NoSuchElementException.class)
                .isThrownBy(() -> recovered.maxEras(UUID.randomUUID()));
    }

    private static GameStarted started(ObjectiveMarkRules edition) {
        return new GameStarted(UUID.randomUUID(), UUID.randomUUID(), List.of(), 3, 30, edition);
    }
}
