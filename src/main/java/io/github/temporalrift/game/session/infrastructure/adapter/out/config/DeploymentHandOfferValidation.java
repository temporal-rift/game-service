package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.shared.domain.model.ActionMode;

/** Protects active games when a deployment changes the default mode for new games. */
@Component
@ConditionalOnProperty(name = "game.simulation.enabled", havingValue = "false", matchIfMissing = true)
class DeploymentHandOfferValidation implements SmartInitializingSingleton {

    private final SessionRulesProperties rules;
    private final GameRepository games;

    DeploymentHandOfferValidation(SessionRulesProperties rules, GameRepository games) {
        this.rules = rules;
        this.games = games;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (rules.actionMode() == ActionMode.SINGLE_SLOT && games.hasInProgressGameInMode(ActionMode.TWO_SLOT)) {
            rules.validateObjectiveHandOffer();
        }
    }
}
