package io.github.temporalrift.game.shared.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;

class GameEraLimitProjectionTest {
    private final GameEditionRepository editions = mock(GameEditionRepository.class);
    private final GameEraLimitProjection limits = new GameEraLimitProjection(editions);

    @Test
    void startingAndRecoveringUseTheSameEdition() {
        var gameId = UUID.randomUUID();
        var started = new GameStarted(gameId, UUID.randomUUID(), List.of(), 3, 30, ObjectiveMarkRules.FIVE_ERAS);
        limits.onGameStarted(started);
        then(editions).should().recordIfAbsent(gameId, started.objectiveMarkRules());

        given(editions.find(gameId)).willReturn(Optional.of(started.objectiveMarkRules()));
        assertThat(limits.maxEras(gameId)).isEqualTo(5);
    }

    @Test
    void anUnknownGameHasNoDefaultLimit() {
        var gameId = UUID.randomUUID();
        given(editions.find(gameId)).willReturn(Optional.empty());
        assertThatExceptionOfType(NoSuchElementException.class).isThrownBy(() -> limits.maxEras(gameId));
    }
}
