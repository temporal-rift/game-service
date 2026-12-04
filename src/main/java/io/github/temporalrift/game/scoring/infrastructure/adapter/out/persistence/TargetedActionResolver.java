package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationResolved;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

/**
 * Resolves the era's outcome-targeted actions — Activist declarations and Revisionist Rewrites and Mimics — against
 * the era terminal barrier and the winning outcomes, recording the action fact each one earns.
 */
@Component
class TargetedActionResolver {

    private final ScoringContextActivistDeclarationJpaRepository activistDeclarationJpaRepository;
    private final ScoringContextRevisionistActionJpaRepository revisionistActionJpaRepository;
    private final ScoringTimelineOutcomeInboxJpaRepository outcomeInboxJpaRepository;
    private final EraResolutionBarrierStore barrier;
    private final ActionFactWriter actionFacts;

    TargetedActionResolver(
            ScoringContextActivistDeclarationJpaRepository activistDeclarationJpaRepository,
            ScoringContextRevisionistActionJpaRepository revisionistActionJpaRepository,
            ScoringTimelineOutcomeInboxJpaRepository outcomeInboxJpaRepository,
            EraResolutionBarrierStore barrier,
            ActionFactWriter actionFacts) {
        this.activistDeclarationJpaRepository = activistDeclarationJpaRepository;
        this.revisionistActionJpaRepository = revisionistActionJpaRepository;
        this.outcomeInboxJpaRepository = outcomeInboxJpaRepository;
        this.barrier = barrier;
        this.actionFacts = actionFacts;
    }

    List<ActivistDeclarationResolved> resolveActivistDeclarations(UUID gameId, int eraNumber) {
        var terminalResolutions = barrier.terminalResolutions(gameId, eraNumber);
        return activistDeclarationJpaRepository.findAllUnresolvedWithLock(gameId, eraNumber).stream()
                .map(declaration -> terminalResolutions.stream()
                        .filter(resolution -> resolution.eventId().equals(declaration.getTargetEventId()))
                        .findFirst()
                        .flatMap(resolution ->
                                resolution.terminalState() == EraResolutionCompleted.TerminalState.OUTCOME_APPLIED
                                        ? outcomeInboxJpaRepository
                                                .findByGameIdAndEraNumberAndEventId(
                                                        gameId, eraNumber, declaration.getTargetEventId())
                                                .map(outcome -> resolveDeclaration(declaration, outcome))
                                        : Optional.of(resolveDeclaration(declaration, null))))
                .flatMap(Optional::stream)
                .toList();
    }

    private ActivistDeclarationResolved resolveDeclaration(
            ScoringContextActivistDeclarationJpaEntity declaration, ScoringTimelineOutcomeInboxJpaEntity outcome) {
        var succeeded = outcome != null && declaration.getTargetOutcomeId().equals(outcome.getWinningOutcomeId());
        declaration.setResolutionSucceeded(succeeded);
        // A recorded declaration was never cancelled (a Nullified one is not recorded). It wins or, when its event
        // resolved with another outcome, misses; a cascaded or stalled event resolved no outcome and scores neither.
        if (outcome != null) {
            boolean rally = declaration.getMode().equals("RALLY");
            ScoreReason reason;
            if (succeeded) {
                reason = rally ? ScoreReason.DECLARED_OUTCOME_WON_WITH_RALLY : ScoreReason.DECLARED_OUTCOME_WON;
            } else {
                reason = rally ? ScoreReason.DECLARED_OUTCOME_MISSED_WITH_RALLY : ScoreReason.DECLARED_OUTCOME_MISSED;
            }
            actionFacts.insert(
                    declaration.getGameId(),
                    declaration.getEraNumber(),
                    declaration.getPlayerId(),
                    Faction.ACTIVISTS,
                    reason,
                    declaration.getTargetEventId(),
                    declaration.getTargetOutcomeId());
        }
        return new ActivistDeclarationResolved(
                declaration.getGameId(), declaration.getEraNumber(), declaration.getPlayerId(), succeeded);
    }

    /**
     * Resolves recorded Rewrite and Mimic targets against the era terminal barrier. A player with no
     * recorded Rewrite has no eligible preference, so they receive neither the preference score nor the
     * miss penalty; a locked Rewrite whose event resolves with another outcome records the miss; a
     * cascaded or stalled target resolves without a score and without waiting for an outcome.
     */
    void resolveRevisionistActions(UUID gameId, int eraNumber) {
        var terminalResolutions = barrier.terminalResolutions(gameId, eraNumber);
        for (var action : revisionistActionJpaRepository.findAllUnresolvedWithLock(gameId, eraNumber)) {
            terminalResolutions.stream()
                    .filter(resolution -> resolution.eventId().equals(action.getTargetEventId()))
                    .findFirst()
                    .ifPresent(resolution -> resolveRevisionistAction(action, resolution));
        }
    }

    private void resolveRevisionistAction(
            ScoringContextRevisionistActionJpaEntity action, EraResolutionCompleted.TerminalResolution resolution) {
        if (resolution.terminalState() != EraResolutionCompleted.TerminalState.OUTCOME_APPLIED) {
            action.setResolved(false);
            return;
        }
        outcomeInboxJpaRepository
                .findByGameIdAndEraNumberAndEventId(
                        action.getGameId(), action.getEraNumber(), action.getTargetEventId())
                .ifPresent(outcome -> {
                    action.setResolved(true);
                    var won = action.getTargetOutcomeId().equals(outcome.getWinningOutcomeId());
                    revisionistReason(action, won)
                            .ifPresent(reason -> actionFacts.insert(
                                    action.getGameId(),
                                    action.getEraNumber(),
                                    action.getPlayerId(),
                                    Faction.REVISIONISTS,
                                    reason,
                                    action.getTargetEventId(),
                                    action.getTargetOutcomeId()));
                });
    }

    // A locked Rewrite that loses is a miss; a Mimic that does not win scores nothing.
    private static Optional<ScoreReason> revisionistReason(
            ScoringContextRevisionistActionJpaEntity action, boolean won) {
        if (SpecialAction.REWRITE.name().equals(action.getAction())) {
            return Optional.of(won ? ScoreReason.SECRET_OUTCOME_WON : ScoreReason.SECRET_OUTCOME_MISSED);
        }
        return won ? Optional.of(ScoreReason.MIMIC_CONTRIBUTED_TO_WIN) : Optional.empty();
    }

    boolean activistDeclarationsResolved(UUID gameId, int eraNumber) {
        return !activistDeclarationJpaRepository.existsByGameIdAndEraNumberAndResolutionSucceededIsNull(
                gameId, eraNumber);
    }

    boolean revisionistActionsResolved(UUID gameId, int eraNumber) {
        return !revisionistActionJpaRepository.existsByGameIdAndEraNumberAndResolvedIsNull(gameId, eraNumber);
    }
}
