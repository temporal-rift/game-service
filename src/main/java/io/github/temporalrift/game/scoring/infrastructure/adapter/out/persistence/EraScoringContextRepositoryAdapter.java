package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.domain.context.EraScoringContext;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContextNotFoundException;
import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationResolved;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

/**
 * The scoring context port. It owns the transaction boundaries and the era readiness markers, and hands each concern
 * to its collaborator: recording facts, assembling the context, the terminal barrier, outcome-targeted actions and
 * Corrupt correlations.
 */
@Component
class EraScoringContextRepositoryAdapter implements EraScoringContextRepository {

    private final EraScoringContextLoader contextLoader;
    private final EraScoringFactRecorder facts;
    private final EraResolutionBarrierStore barrier;
    private final TargetedActionResolver targetedActions;
    private final CorruptCorrelationStore corruptCorrelations;
    private final ScoringContextPlayerJpaRepository playerJpaRepository;
    private final ScoringContextEraOutcomeExpectationJpaRepository eraOutcomeExpectationJpaRepository;
    private final ScoringContextActionFactsReadyJpaRepository actionFactsReadyJpaRepository;

    EraScoringContextRepositoryAdapter(
            EraScoringContextLoader contextLoader,
            EraScoringFactRecorder facts,
            EraResolutionBarrierStore barrier,
            TargetedActionResolver targetedActions,
            CorruptCorrelationStore corruptCorrelations,
            ScoringContextPlayerJpaRepository playerJpaRepository,
            ScoringContextEraOutcomeExpectationJpaRepository eraOutcomeExpectationJpaRepository,
            ScoringContextActionFactsReadyJpaRepository actionFactsReadyJpaRepository) {
        this.contextLoader = contextLoader;
        this.facts = facts;
        this.barrier = barrier;
        this.targetedActions = targetedActions;
        this.corruptCorrelations = corruptCorrelations;
        this.playerJpaRepository = playerJpaRepository;
        this.eraOutcomeExpectationJpaRepository = eraOutcomeExpectationJpaRepository;
        this.actionFactsReadyJpaRepository = actionFactsReadyJpaRepository;
    }

    @Override
    @Transactional
    public EraScoringContext getRequired(UUID gameId, int eraNumber) {
        return contextLoader.load(gameId, eraNumber);
    }

    @Override
    public int expectedOutcomeCount(UUID gameId, int eraNumber) {
        return eraOutcomeExpectationJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringContextEraOutcomeExpectationJpaEntity::getExpectedOutcomeCount)
                .orElseThrow(() -> new EraScoringContextNotFoundException(gameId, eraNumber));
    }

    @Override
    @Transactional
    public void upsertPlayerFaction(UUID gameId, UUID playerId, Faction faction) {
        // Native ON CONFLICT, not check-then-insert: Modulith listeners are at-least-once and a
        // concurrent redelivery must not create a duplicate (game_id, player_id) row.
        playerJpaRepository.upsert(UUID.randomUUID(), gameId, playerId, faction.name());
    }

    @Override
    @Transactional
    public void upsertExpectedOutcomeCount(UUID gameId, int eraNumber, int expectedOutcomeCount) {
        eraOutcomeExpectationJpaRepository.upsert(UUID.randomUUID(), gameId, eraNumber, expectedOutcomeCount);
    }

    @Override
    public void recordChainFact(
            UUID envelopeId, UUID gameId, UUID playerId, UUID chainId, ScoreReason reason, int eraNumber) {
        barrier.requireUnscored(gameId, eraNumber, envelopeId);
        facts.recordChainFact(envelopeId, gameId, playerId, chainId, reason, eraNumber);
    }

    @Override
    public void recordParadoxCascadeFact(
            UUID gameId, int eraNumber, UUID paradoxId, UUID affectedEventId, List<UUID> detonatedByPlayerIds) {
        facts.recordParadoxCascadeFact(gameId, eraNumber, paradoxId, affectedEventId, detonatedByPlayerIds);
    }

    @Override
    // REQUIRES_NEW, not the default REQUIRED: onEraActionFactsFinalized calls this and then
    // markActionFactsReady/tryComplete() in the same @ApplicationModuleListener transaction. If
    // tryComplete() throws — e.g. a transient EraScoringContextNotFoundException while EventsDrawn's
    // own listener is still landing — that must not roll back a fact this method already wrote.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void upsertWrittenOutcome(
            UUID gameId, int eraNumber, int roundNumber, UUID eventId, UUID outcomeId, UUID playerId) {
        facts.upsertWrittenOutcome(gameId, eraNumber, roundNumber, eventId, outcomeId, playerId);
    }

    @Override
    @Transactional
    public void recordAnnihilation(AnnihilationResolved resolution) {
        facts.recordAnnihilation(resolution);
    }

    @Override
    @Transactional
    public void recordMimicCopy(MimicCopyResolved copy) {
        facts.recordMimicCopy(copy);
    }

    @Override
    @Transactional
    public void recordClearedLink(UUID envelopeId, ChainLinkInvalidated link) {
        if (link.cause() != ChainLinkInvalidated.Cause.GAME_ENDED) {
            barrier.requireUnscored(link.gameId(), link.eraNumber(), envelopeId);
        }
        facts.recordClearedLink(envelopeId, link);
    }

    @Override
    @Transactional
    public void recordActionFact(UUID gameId, int eraNumber, UUID playerId, Faction faction, ScoreReason reason) {
        facts.recordActionFact(gameId, eraNumber, playerId, faction, reason);
    }

    @Override
    @Transactional
    public void upsertActivistDeclaration(ActivistDeclarationRecorded declaration) {
        facts.upsertActivistDeclaration(declaration);
    }

    @Override
    @Transactional
    public void saveEraResolutionCompleted(EraResolutionCompleted resolution) {
        barrier.save(resolution);
    }

    @Override
    public boolean eraResolutionCompleted(UUID gameId, int eraNumber) {
        return barrier.isCompleted(gameId, eraNumber);
    }

    @Override
    public List<PendingEraScoringCompletion> findResolvedErasNotYetScored() {
        return barrier.findResolvedErasNotYetScored();
    }

    @Override
    public List<EraResolutionCompleted.TerminalResolution> terminalResolutions(UUID gameId, int eraNumber) {
        return barrier.terminalResolutions(gameId, eraNumber);
    }

    @Override
    public boolean missingChainFacts(UUID gameId, int eraNumber) {
        return contextLoader.missingChainFacts(gameId, eraNumber);
    }

    @Override
    public List<UUID> pendingCascadeEventIds(UUID gameId, int eraNumber) {
        return contextLoader.pendingCascadeEventIds(gameId, eraNumber);
    }

    @Override
    @Transactional
    public List<ActivistDeclarationResolved> resolveActivistDeclarations(UUID gameId, int eraNumber) {
        return targetedActions.resolveActivistDeclarations(gameId, eraNumber);
    }

    @Override
    public boolean activistDeclarationsResolved(UUID gameId, int eraNumber) {
        return targetedActions.activistDeclarationsResolved(gameId, eraNumber);
    }

    @Override
    public boolean actionFactsReady(UUID gameId, int eraNumber) {
        return actionFactsReadyJpaRepository.existsById(new GameEraKey(gameId, eraNumber));
    }

    @Override
    // REQUIRES_NEW, not the default REQUIRED: this must commit and become durable independently of
    // whatever the caller does afterward (e.g. ScoringContextProjectionEventListener.onActionRoundClosed
    // also calls EraScoringCompletionChecker.tryComplete() in the same @ApplicationModuleListener
    // transaction). If tryComplete() throws — e.g. the era's context genuinely is not ready yet — that
    // must not roll back the readiness marker this method just wrote.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markActionFactsReady(UUID gameId, int eraNumber) {
        actionFactsReadyJpaRepository.insertIfAbsent(gameId, eraNumber);
    }

    @Override
    @Transactional
    public void recordRevisionistAction(
            UUID gameId, int eraNumber, UUID playerId, SpecialAction action, UUID targetEventId, UUID targetOutcomeId) {
        facts.recordRevisionistAction(gameId, eraNumber, playerId, action, targetEventId, targetOutcomeId);
    }

    @Override
    @Transactional
    public void resolveRevisionistActions(UUID gameId, int eraNumber) {
        targetedActions.resolveRevisionistActions(gameId, eraNumber);
    }

    @Override
    public boolean revisionistActionsResolved(UUID gameId, int eraNumber) {
        return targetedActions.revisionistActionsResolved(gameId, eraNumber);
    }

    @Override
    // REQUIRES_NEW for the same reason as upsertWrittenOutcome above:
    // onEraActionFactsFinalized calls this and then markActionFactsReady/tryComplete() in the same
    // listener transaction. If tryComplete() throws, that must not roll back a declaration this
    // method already wrote.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFulfillmentDeclaration(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
        facts.recordFulfillmentDeclaration(gameId, eraNumber, playerId, targetEventId);
    }

    @Override
    @Transactional
    public void recordStabilize(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
        facts.recordStabilize(gameId, eraNumber, playerId, targetEventId);
    }

    @Override
    @Transactional
    public void recordCorruptCorrelation(
            UUID gameId, int eraNumber, EraActionFactsFinalized.CorruptCorrelationFact correlation) {
        corruptCorrelations.recordCorrelation(gameId, eraNumber, correlation);
    }

    @Override
    @Transactional
    public void confirmCorruptInversion(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID cardInstanceId, boolean tookEffect) {
        corruptCorrelations.confirmInversion(gameId, eraNumber, corruptingPlayerId, cardInstanceId, tookEffect);
    }

    @Override
    @Transactional
    public void confirmCorruptInversionForTarget(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID targetEventId, boolean tookEffect) {
        corruptCorrelations.confirmInversionForTarget(gameId, eraNumber, corruptingPlayerId, targetEventId, tookEffect);
    }
}
