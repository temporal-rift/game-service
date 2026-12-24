package io.github.temporalrift.game.scoring.application.command;

import java.util.Objects;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted.TerminalState;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoreRulesPort;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEraCompletionRepository;
import io.github.temporalrift.game.scoring.domain.port.out.TimelineOutcomeInboxRepository;

/**
 * Scores an era once all local prerequisites and the terminal facts named by Timeline are durable.
 * Each input can arrive last. The sweep retries when concurrent transactions miss each other's writes.
 */
@Component
public class EraScoringCompletionChecker {

    private final EraScoringContextRepository contextRepository;
    private final ScoreRulesPort scoreRules;
    private final TimelineOutcomeInboxRepository outcomeInboxRepository;
    private final ScoringEraCompletionRepository scoringEraCompletionRepository;
    private final UpdateScoresCommandHandler updateScoresCommandHandler;
    private final ApplicationEventPublisher applicationEventPublisher;

    public EraScoringCompletionChecker(
            ScoreRulesPort scoreRules,
            EraScoringContextRepository contextRepository,
            TimelineOutcomeInboxRepository outcomeInboxRepository,
            ScoringEraCompletionRepository scoringEraCompletionRepository,
            UpdateScoresCommandHandler updateScoresCommandHandler,
            ApplicationEventPublisher applicationEventPublisher) {
        this.contextRepository = Objects.requireNonNull(contextRepository);
        this.scoreRules = Objects.requireNonNull(scoreRules);
        this.outcomeInboxRepository = Objects.requireNonNull(outcomeInboxRepository);
        this.scoringEraCompletionRepository = Objects.requireNonNull(scoringEraCompletionRepository);
        this.updateScoresCommandHandler = Objects.requireNonNull(updateScoresCommandHandler);
        this.applicationEventPublisher = Objects.requireNonNull(applicationEventPublisher);
    }

    // Callers that already run inside a transaction (Kafka listeners, @ApplicationModuleListener) simply
    // join it, unchanged from before this annotation existed. ScoringCompletionSweep's plain @Scheduled
    // method has no ambient transaction, and tryMarkScoringComplete below requires one (MANDATORY) --
    // without this, every sweep invocation that reaches real work throws and is silently swallowed by
    // the sweep's own per-item catch, so scoring is never actually completed by the sweep.
    @Transactional
    public void tryComplete(UUID gameId, int eraNumber) {
        if (!contextRepository.actionFactsReady(gameId, eraNumber)) {
            return;
        }
        if (!contextRepository.eraResolutionCompleted(gameId, eraNumber)
                || contextRepository.missingChainFacts(gameId, eraNumber)
                || contextRepository.missingActionFacts(gameId, eraNumber, scoreRules.mimicRequiresCopiedTransfer())) {
            return;
        }
        resolveOutstanding(gameId, eraNumber);
        if (!contextRepository.activistDeclarationsResolved(gameId, eraNumber)) {
            return;
        }
        if (!contextRepository.revisionistActionsResolved(gameId, eraNumber)) {
            return;
        }
        var terminals = contextRepository.terminalResolutions(gameId, eraNumber);
        var required = terminals.stream()
                .filter(t -> t.terminalState() == TerminalState.OUTCOME_APPLIED)
                .toList();
        var outcomes = outcomeInboxRepository.findByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(outcome -> required.stream().anyMatch(t -> t.matches(outcome)))
                .toList();
        if (required.stream().anyMatch(t -> outcomes.stream().noneMatch(t::matches))) {
            return;
        }
        var cascaded = terminals.stream()
                .filter(t -> t.terminalState() == TerminalState.CASCADED)
                .map(t -> t.eventId())
                .toList();
        if (!cascaded.isEmpty()
                && !contextRepository.pendingCascadeEventIds(gameId, eraNumber).containsAll(cascaded)) {
            return;
        }
        if (!scoringEraCompletionRepository.tryMarkScoringComplete(gameId, eraNumber)) {
            return;
        }
        updateScoresCommandHandler.handle(new UpdateEraScoresCommand(gameId, eraNumber, outcomes));
    }

    // The projection listener that records the era's Revisionist actions and Activist declarations and the Kafka
    // consumer that stores its outcomes each resolve right after their own write, inside their own transaction. When
    // the two overlap, each can miss the other's uncommitted write and nothing resolves the rows afterwards, so the
    // era would never be scored. Resolving again here, where every trigger (including the sweep) decides readiness,
    // repairs that. Both resolutions are idempotent and return or score only what they resolve in this call.
    private void resolveOutstanding(UUID gameId, int eraNumber) {
        contextRepository.resolveRevisionistActions(gameId, eraNumber);
        contextRepository
                .resolveActivistDeclarations(gameId, eraNumber)
                .forEach(applicationEventPublisher::publishEvent);
    }
}
