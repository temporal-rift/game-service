package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.ending.StandingsCompatibility;

/** Fails startup when the deployment's standings format conflicts with its victory or stabilization rules. */
@Component
class StandingsCompatibilityCheck {

    StandingsCompatibilityCheck(
            StandingsRulesProperties standings, SessionVictoryRulesProperties victory, SessionRulesProperties session) {
        StandingsCompatibility.conflict(
                        standings.format(),
                        victory.normalVictory(),
                        session.stabilization().factionClaims())
                .ifPresent(conflict -> {
                    throw new IllegalStateException(conflict);
                });
    }
}
