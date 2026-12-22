package io.github.temporalrift.game.shared.application;

import java.util.UUID;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@Component
class GameEraLimitProjection implements GameEraLimits {
    private final GameEditionRepository editions;
    private final GameRulesPort defaults;

    GameEraLimitProjection(GameEditionRepository editions, GameRulesPort defaults) {
        this.editions = editions;
        this.defaults = defaults;
    }

    /** Join game creation so even the first round observes the edition before any asynchronous delivery. */
    @EventListener
    void onGameStarted(GameStarted event) {
        if (event.objectiveMarkRules() != null) {
            editions.recordIfAbsent(event.gameId(), event.objectiveMarkRules());
        }
    }

    @Override
    public int maxEras(UUID gameId) {
        return editions.find(gameId).map(ObjectiveMarkRules::maxEras).orElseGet(defaults::maxEras);
    }
}
