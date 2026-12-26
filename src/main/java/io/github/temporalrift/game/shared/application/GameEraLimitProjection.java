package io.github.temporalrift.game.shared.application;

import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;

@Component
class GameEraLimitProjection implements GameEraLimits {
    private final GameEditionRepository editions;

    GameEraLimitProjection(GameEditionRepository editions) {
        this.editions = editions;
    }

    /** Join game creation so even the first round observes the edition before any asynchronous delivery. */
    @EventListener
    void onGameStarted(GameStarted event) {
        editions.recordIfAbsent(event.gameId(), event.objectiveMarkRules());
    }

    @Override
    public int maxEras(UUID gameId) {
        return editions.find(gameId).orElseThrow().maxEras();
    }
}
