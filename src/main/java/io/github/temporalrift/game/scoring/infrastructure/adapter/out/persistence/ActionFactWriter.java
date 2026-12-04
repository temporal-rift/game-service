package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.shared.domain.model.Faction;

/** Writes an action scoring fact once; a redelivered fact for the same reason and target is ignored. */
@Component
class ActionFactWriter {

    private final ScoringContextActionFactJpaRepository actionFactJpaRepository;

    ActionFactWriter(ScoringContextActionFactJpaRepository actionFactJpaRepository) {
        this.actionFactJpaRepository = actionFactJpaRepository;
    }

    void insert(
            UUID gameId,
            int eraNumber,
            UUID playerId,
            Faction faction,
            ScoreReason reason,
            UUID targetEventId,
            UUID targetOutcomeId) {
        actionFactJpaRepository.insertIfAbsent(new ActionFactRow(
                UUID.randomUUID(),
                gameId,
                eraNumber,
                playerId,
                faction.name(),
                reason.name(),
                targetEventId,
                targetOutcomeId));
    }
}
