package io.github.temporalrift.game.scoring.application.command;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.temporalrift.game.GameServiceIntegrationTest;
import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.OutcomeApplied;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.PlayerScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.TimelineOutcomeInboxRepository;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

@GameServiceIntegrationTest
class ScoringCompletionRecoveryIT {

    @Autowired
    EraScoringContextRepository contextRepository;

    @Autowired
    TimelineOutcomeInboxRepository outcomeInboxRepository;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Autowired
    ScoringCompletionSweep sweep;

    @Autowired
    EraScoringCompletionChecker checker;

    @Autowired
    PlayerScoreRepository scores;

    @Test
    void readinessCannotEscapeAnUncommittedOrRolledBackProjection() {
        var game = UUID.randomUUID();
        var reader = new TransactionTemplate(transactionTemplate.getTransactionManager());
        reader.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transactionTemplate.executeWithoutResult(status -> {
            contextRepository.recordRevisionistAction(
                    game, 1, UUID.randomUUID(), SpecialAction.REWRITE, UUID.randomUUID(), UUID.randomUUID());
            contextRepository.markActionFactsReady(game, 1);
            assertThat(contextRepository.actionFactsReady(game, 1)).isTrue();
            reader.executeWithoutResult(
                    _ -> assertThat(contextRepository.actionFactsReady(game, 1)).isFalse());
            status.setRollbackOnly();
        });
        assertThat(contextRepository.actionFactsReady(game, 1)).isFalse();
    }

    @Test
    void cascadeBeforeClosureIsChargedOnceAcrossConcurrentRetries() throws Exception {
        var gameId = UUID.randomUUID();
        var event = UUID.randomUUID();
        var player = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(_ -> {
            contextRepository.upsertPlayerFaction(gameId, player, Faction.ACTIVISTS);
            contextRepository.upsertExpectedOutcomeCount(gameId, 1, 1);
            contextRepository.recordParadoxCascadeFact(gameId, 1, UUID.randomUUID(), event, List.of(player));
            contextRepository.markActionFactsReady(gameId, 1);
            checker.tryComplete(gameId, 1);
            assertThat(scores.findAllByGameId(gameId)).isEmpty();
            contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(
                    gameId,
                    1,
                    List.of(new EraResolutionCompleted.TerminalResolution(
                            event, 0, EraResolutionCompleted.TerminalState.CASCADED, null))));
        });
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> completeAfterBarrier(gameId, start));
            var second = executor.submit(() -> completeAfterBarrier(gameId, start));
            first.get(30, TimeUnit.SECONDS);
            second.get(30, TimeUnit.SECONDS);
        }
        checker.tryComplete(gameId, 1);
        assertThat(scores.findAllByGameId(gameId))
                .singleElement()
                .satisfies(score -> assertThat(score.history())
                        .filteredOn(entry -> entry.reason() == ScoreReason.PARADOX_CASCADE_PENALTY)
                        .hasSize(1));
    }

    private Void completeAfterBarrier(UUID gameId, CyclicBarrier start) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        checker.tryComplete(gameId, 1);
        return null;
    }

    @Test
    void competingErasShareOnePenaltyAndRollbackRestoresTheClaim() throws Exception {
        var gameId = UUID.randomUUID();
        var event = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(_ -> {
            contextRepository.upsertPlayerFaction(gameId, UUID.randomUUID(), Faction.ACTIVISTS);
            for (int era : List.of(1, 2)) {
                contextRepository.recordParadoxCascadeFact(gameId, era, UUID.randomUUID(), event, List.of());
                contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(
                        gameId,
                        era,
                        List.of(new EraResolutionCompleted.TerminalResolution(
                                event, 0, EraResolutionCompleted.TerminalState.CASCADED, null))));
            }
        });
        transactionTemplate.executeWithoutResult(status -> {
            assertThat(contextRepository.getRequired(gameId, 1).paradoxCascadeFacts())
                    .hasSize(1);
            status.setRollbackOnly();
        });
        var start = new CyclicBarrier(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> claimCascade(gameId, 1, event, start));
            var second = executor.submit(() -> claimCascade(gameId, 2, event, start));
            assertThat(List.of(first.get(30, TimeUnit.SECONDS), second.get(30, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
    }

    private boolean claimCascade(UUID gameId, int era, UUID event, CyclicBarrier start) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        return transactionTemplate.execute(_ -> {
            var context = contextRepository.getRequired(gameId, era);
            assertThat(context.paradoxCascadeFacts()).hasSize(1);
            return context.priorCascadePenaltyEventIds().contains(event);
        });
    }

    @Test
    void waitsForTheMatchingOutcomeAndCascade() {
        var gameId = UUID.randomUUID();
        var applied = UUID.randomUUID();
        var winner = UUID.randomUUID();
        var cascaded = UUID.randomUUID();
        var pending = new PendingEraScoringCompletion(gameId, 1);
        transactionTemplate.executeWithoutResult(_ -> {
            contextRepository.upsertPlayerFaction(gameId, UUID.randomUUID(), Faction.ACTIVISTS);
            contextRepository.upsertExpectedOutcomeCount(gameId, 1, 3);
            contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(
                    gameId,
                    1,
                    List.of(
                            new EraResolutionCompleted.TerminalResolution(
                                    applied, 0, EraResolutionCompleted.TerminalState.OUTCOME_APPLIED, winner),
                            new EraResolutionCompleted.TerminalResolution(
                                    cascaded, 1, EraResolutionCompleted.TerminalState.CASCADED, null),
                            new EraResolutionCompleted.TerminalResolution(
                                    UUID.randomUUID(), 2, EraResolutionCompleted.TerminalState.STALLED, null))));
            contextRepository.markActionFactsReady(gameId, 1);
            outcomeInboxRepository.save(new OutcomeApplied(gameId, 1, UUID.randomUUID(), winner, List.of(), List.of()));
        });
        checker.tryComplete(gameId, 1);
        assertThat(contextRepository.findResolvedErasNotYetScored()).contains(pending);
        transactionTemplate.executeWithoutResult(
                _ -> outcomeInboxRepository.save(new OutcomeApplied(gameId, 1, applied, winner, List.of(), List.of())));
        checker.tryComplete(gameId, 1);
        assertThat(contextRepository.findResolvedErasNotYetScored()).contains(pending);
        transactionTemplate.executeWithoutResult(
                _ -> contextRepository.recordParadoxCascadeFact(gameId, 1, UUID.randomUUID(), cascaded, List.of()));
        checker.tryComplete(gameId, 1);
        assertThat(contextRepository.findResolvedErasNotYetScored()).doesNotContain(pending);
    }

    @Test
    void sweep_completesAnEraWhoseRecordingAndResolutionMissedEachOther() {
        // The state two overlapping transactions leave behind: the listener recorded the era's Revisionist action and
        // Activist declaration, the consumer stored the outcome and the resolution barrier, and each resolved before
        // the other's write was visible — so everything is stored and nothing is resolved.
        var gameId = UUID.randomUUID();
        var revisionistId = UUID.randomUUID();
        var activistId = UUID.randomUUID();
        var eraNumber = 1;
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();
        transactionTemplate.executeWithoutResult(_ -> {
            contextRepository.upsertPlayerFaction(gameId, revisionistId, Faction.REVISIONISTS);
            contextRepository.upsertPlayerFaction(gameId, activistId, Faction.ACTIVISTS);
            contextRepository.upsertExpectedOutcomeCount(gameId, eraNumber, 1);
            contextRepository.upsertActivistDeclaration(new ActivistDeclarationRecorded(
                    gameId, eraNumber, 1, activistId, SpecialAction.RALLY, eventId, outcomeId));
            contextRepository.recordRevisionistAction(
                    gameId, eraNumber, revisionistId, SpecialAction.REWRITE, eventId, outcomeId);
            outcomeInboxRepository.save(
                    new OutcomeApplied(gameId, eraNumber, eventId, outcomeId, List.of(), List.of()));
            contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(
                    gameId,
                    eraNumber,
                    List.of(new EraResolutionCompleted.TerminalResolution(
                            eventId, 0, EraResolutionCompleted.TerminalState.OUTCOME_APPLIED, outcomeId))));
            contextRepository.markActionFactsReady(gameId, eraNumber);
        });
        assertThat(contextRepository.activistDeclarationsResolved(gameId, eraNumber))
                .isFalse();
        assertThat(contextRepository.revisionistActionsResolved(gameId, eraNumber))
                .isFalse();
        assertThat(contextRepository.findResolvedErasNotYetScored())
                .contains(new PendingEraScoringCompletion(gameId, eraNumber));

        sweep.sweep();

        assertThat(contextRepository.activistDeclarationsResolved(gameId, eraNumber))
                .isTrue();
        assertThat(contextRepository.revisionistActionsResolved(gameId, eraNumber))
                .isTrue();
        assertThat(contextRepository.findResolvedErasNotYetScored())
                .noneMatch(pending -> pending.gameId().equals(gameId));
    }
}
