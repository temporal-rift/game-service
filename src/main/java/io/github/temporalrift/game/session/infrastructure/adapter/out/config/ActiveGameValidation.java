package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.shared.domain.model.ActionMode;

/** Refuse incompatible games before timers and message consumers start. */
@Component
class ActiveGameValidation implements SmartInitializingSingleton {

    private final GameRepository games;

    ActiveGameValidation(GameRepository games) {
        this.games = games;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (games.hasInProgressGameInMode(ActionMode.SINGLE_SLOT)) {
            throw new IllegalStateException("Cannot resume single-slot games with plan-only round resolution");
        }
    }
}
