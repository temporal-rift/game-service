package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.port.out.GameRepository;

/** Refuse incompatible games before timers and message consumers start. */
@Component
class ActiveGameValidation implements SmartInitializingSingleton {

    private final GameRepository games;

    ActiveGameValidation(GameRepository games) {
        this.games = games;
    }

    @Override
    public void afterSingletonsInstantiated() {
        if (games.hasIncompatibleActiveGame()) {
            throw new IllegalStateException("Cannot resume games without two slots and objective mark rules");
        }
    }
}
