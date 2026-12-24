package io.github.temporalrift.game.scoring.application.listener;

import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.temporalrift.game.scoring.application.command.EraScoringCompletionChecker;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.RevisionistExposureRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoreRulesPort;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.event.FactionAssigned;
import io.github.temporalrift.game.shared.domain.event.ForesightDeclared;
import io.github.temporalrift.game.shared.domain.event.StabilizePlayed;
import io.github.temporalrift.game.shared.domain.model.Faction;

@Component
class ScoringContextProjectionEventListener {

    private static final Logger log = LoggerFactory.getLogger(ScoringContextProjectionEventListener.class);

    private final EraScoringContextRepository contextRepository;
    private final EraScoringCompletionChecker completionChecker;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final RevisionistExposureRepository revisionistExposureRepository;
    private final ScoreRulesPort scoreRules;
    private final TransactionTemplate finalization;

    ScoringContextProjectionEventListener(
            EraScoringContextRepository contextRepository,
            EraScoringCompletionChecker completionChecker,
            ApplicationEventPublisher applicationEventPublisher,
            RevisionistExposureRepository revisionistExposureRepository,
            ScoreRulesPort scoreRules,
            PlatformTransactionManager transactions) {
        this.finalization = new TransactionTemplate(transactions);
        finalization.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.scoreRules = scoreRules;
        this.contextRepository = contextRepository;
        this.completionChecker = completionChecker;
        this.applicationEventPublisher = applicationEventPublisher;
        this.revisionistExposureRepository = revisionistExposureRepository;
    }

    @ApplicationModuleListener
    void onFactionAssigned(FactionAssigned event) {
        var faction = Faction.tryParse(event.faction()).orElse(null);
        if (faction == null) {
            log.warn(
                    "Invalid faction '{}' for player {} in game {} — skipping scoring context projection",
                    event.faction(),
                    event.playerId(),
                    event.gameId());
            return;
        }
        contextRepository.upsertPlayerFaction(event.gameId(), event.playerId(), faction);
    }

    @ApplicationModuleListener
    void onEventsDrawn(EventsDrawn event) {
        contextRepository.upsertExpectedOutcomeCount(
                event.gameId(), event.eraNumber(), event.events().size());
    }

    /**
     * Synchronous, in the submitting transaction: the submission reaches timeline-service only through the outbox
     * after that transaction commits, so the Stabilize is recorded before the era can resolve and be scored.
     */
    @EventListener
    void onStabilizePlayed(StabilizePlayed event) {
        contextRepository.recordStabilize(event.gameId(), event.eraNumber(), event.playerId(), event.targetEventId());
    }

    @ApplicationModuleListener
    void onForesightDeclared(ForesightDeclared event) {
        contextRepository.upsertWrittenOutcome(
                event.gameId(),
                event.eraNumber(),
                event.roundNumber(),
                event.eventId(),
                event.outcomeId(),
                event.playerId());
    }

    @ApplicationModuleListener
    void onEraActionFactsFinalized(EraActionFactsFinalized event) {
        // Keep the entire projection durable if the subsequent completion attempt needs a retry.
        finalization.executeWithoutResult(_ -> recordFinalizedFacts(event));
        publishResolutions(event.gameId(), event.eraNumber());
        completionChecker.tryComplete(event.gameId(), event.eraNumber());
    }

    private void recordFinalizedFacts(EraActionFactsFinalized event) {
        // Redundant with onForesightDeclared for this same round, but harmless:
        // both paths are idempotent upserts. This is the path that is *guaranteed* complete for the
        // final round, since it is built from the round's own submittedActions at close() time rather
        // than raced against independently-dispatched per-submission listeners.
        event.foresightFacts()
                .forEach(fact -> contextRepository.upsertWrittenOutcome(
                        event.gameId(),
                        event.eraNumber(),
                        fact.roundNumber(),
                        fact.eventId(),
                        fact.outcomeId(),
                        fact.playerId()));
        event.exposeFacts().stream()
                .filter(fact -> exposeEarnsResult(fact, event.activistDeclarationFacts()))
                .forEach(fact -> contextRepository.recordActionFact(
                        event.gameId(),
                        event.eraNumber(),
                        fact.activistPlayerId(),
                        Faction.ACTIVISTS,
                        ScoreReason.EXPOSE_SIGNATURE_REVEALED));
        event.activistDeclarationFacts()
                .forEach(fact -> contextRepository.upsertActivistDeclaration(new ActivistDeclarationRecorded(
                        event.gameId(),
                        event.eraNumber(),
                        1,
                        fact.playerId(),
                        fact.mode(),
                        fact.targetEventId(),
                        fact.targetOutcomeId())));
        event.revisionistFacts()
                .forEach(fact -> contextRepository.recordRevisionistAction(
                        event.gameId(),
                        event.eraNumber(),
                        fact.playerId(),
                        fact.action(),
                        fact.targetEventId(),
                        fact.targetOutcomeId()));
        event.fulfillmentFacts()
                .forEach(fact -> contextRepository.recordFulfillmentDeclaration(
                        event.gameId(), event.eraNumber(), fact.playerId(), fact.targetEventId()));
        event.corruptCorrelationFacts()
                .forEach(fact -> contextRepository.recordCorruptCorrelation(event.gameId(), event.eraNumber(), fact));
        // Recorded before the era can complete, so a final-era exposure precedes the final-era bonus evaluation.
        event.tracedMimicPlayerIds()
                .forEach(playerId -> revisionistExposureRepository.recordExposure(event.gameId(), playerId));
        contextRepository.resolveRevisionistActions(event.gameId(), event.eraNumber());
        contextRepository.markActionFactsReady(event.gameId(), event.eraNumber());
    }

    /**
     * Decided once, when the era's facts are finalized: the declaration facts are already without any cancelled by a
     * Round 1 Nullify, so an Activist absent from them has no recorded declaration.
     */
    private boolean exposeEarnsResult(
            EraActionFactsFinalized.ExposeFact expose,
            List<EraActionFactsFinalized.ActivistDeclarationFact> declarations) {
        if (!scoreRules.exposeRequiresDeclaredEvent()) {
            return true;
        }
        return expose.targetEventId() != null
                && declarations.stream()
                        .anyMatch(declaration -> declaration.playerId().equals(expose.activistPlayerId())
                                && expose.targetEventId().equals(declaration.targetEventId()));
    }

    private void publishResolutions(UUID gameId, int eraNumber) {
        contextRepository
                .resolveActivistDeclarations(gameId, eraNumber)
                .forEach(applicationEventPublisher::publishEvent);
    }
}
