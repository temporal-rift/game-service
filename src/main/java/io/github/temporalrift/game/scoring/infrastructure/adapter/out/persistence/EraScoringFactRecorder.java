package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

/**
 * Records the facts an era's scoring context is later assembled from. Each write is idempotent, because the events
 * that carry these facts are delivered at least once.
 */
@Component
class EraScoringFactRecorder {

    private final ScoringContextChainFactJpaRepository chainFactJpaRepository;
    private final ScoringContextParadoxCascadeFactJpaRepository paradoxCascadeFactJpaRepository;
    private final ScoringContextEventOutcomeJpaRepository eventOutcomeJpaRepository;
    private final ScoringContextAnnihilatedOutcomeJpaRepository annihilatedOutcomeJpaRepository;
    private final ScoringContextMimicCopyJpaRepository mimicCopyJpaRepository;
    private final ScoringContextClearedLinkJpaRepository clearedLinkJpaRepository;
    private final ScoringContextFulfillmentDeclarationJpaRepository fulfillmentDeclarationJpaRepository;
    private final ScoringContextStabilizeJpaRepository stabilizeJpaRepository;
    private final ScoringContextActivistDeclarationJpaRepository activistDeclarationJpaRepository;
    private final ScoringContextRevisionistActionJpaRepository revisionistActionJpaRepository;
    private final ActionFactWriter actionFacts;

    EraScoringFactRecorder(
            ScoringContextChainFactJpaRepository chainFactJpaRepository,
            ScoringContextParadoxCascadeFactJpaRepository paradoxCascadeFactJpaRepository,
            ScoringContextEventOutcomeJpaRepository eventOutcomeJpaRepository,
            ScoringContextAnnihilatedOutcomeJpaRepository annihilatedOutcomeJpaRepository,
            ScoringContextMimicCopyJpaRepository mimicCopyJpaRepository,
            ScoringContextClearedLinkJpaRepository clearedLinkJpaRepository,
            ScoringContextFulfillmentDeclarationJpaRepository fulfillmentDeclarationJpaRepository,
            ScoringContextStabilizeJpaRepository stabilizeJpaRepository,
            ScoringContextActivistDeclarationJpaRepository activistDeclarationJpaRepository,
            ScoringContextRevisionistActionJpaRepository revisionistActionJpaRepository,
            ActionFactWriter actionFacts) {
        this.chainFactJpaRepository = chainFactJpaRepository;
        this.paradoxCascadeFactJpaRepository = paradoxCascadeFactJpaRepository;
        this.eventOutcomeJpaRepository = eventOutcomeJpaRepository;
        this.annihilatedOutcomeJpaRepository = annihilatedOutcomeJpaRepository;
        this.mimicCopyJpaRepository = mimicCopyJpaRepository;
        this.clearedLinkJpaRepository = clearedLinkJpaRepository;
        this.fulfillmentDeclarationJpaRepository = fulfillmentDeclarationJpaRepository;
        this.stabilizeJpaRepository = stabilizeJpaRepository;
        this.activistDeclarationJpaRepository = activistDeclarationJpaRepository;
        this.revisionistActionJpaRepository = revisionistActionJpaRepository;
        this.actionFacts = actionFacts;
    }

    void recordChainFact(UUID envelopeId, UUID gameId, UUID playerId, UUID chainId, ScoreReason reason, int eraNumber) {
        var entity = new ScoringContextChainFactJpaEntity();
        entity.setId(envelopeId);
        entity.setGameId(gameId);
        entity.setPlayerId(playerId);
        entity.setChainId(chainId);
        entity.setReason(reason.name());
        entity.setEraNumber(eraNumber);
        entity.setConsumed(false);
        chainFactJpaRepository.save(entity);
    }

    void recordParadoxCascadeFact(
            UUID gameId, int eraNumber, UUID paradoxId, UUID affectedEventId, List<UUID> detonatedByPlayerIds) {
        var entity = new ScoringContextParadoxCascadeFactJpaEntity();
        entity.setId(UUID.randomUUID());
        entity.setGameId(gameId);
        entity.setEraNumber(eraNumber);
        entity.setParadoxId(paradoxId);
        entity.setAffectedEventId(affectedEventId);
        entity.setDetonatedByPlayerIds(detonatedByPlayerIds);
        entity.setConsumed(false);
        paradoxCascadeFactJpaRepository.save(entity);
    }

    void upsertWrittenOutcome(
            UUID gameId, int eraNumber, int roundNumber, UUID eventId, UUID outcomeId, UUID playerId) {
        eventOutcomeJpaRepository.insertWrittenOutcomeIfEarliest(
                UUID.randomUUID(), gameId, eraNumber, roundNumber, eventId, outcomeId, playerId);
    }

    void recordAnnihilation(AnnihilationResolved resolution) {
        annihilatedOutcomeJpaRepository.insertIfAbsent(UUID.randomUUID(), resolution);
    }

    void recordMimicCopy(MimicCopyResolved copy) {
        mimicCopyJpaRepository.insertIfAbsent(UUID.randomUUID(), copy);
    }

    void recordClearedLink(UUID envelopeId, ChainLinkInvalidated link) {
        clearedLinkJpaRepository.insertIfAbsent(envelopeId, link);
    }

    void recordActionFact(UUID gameId, int eraNumber, UUID playerId, Faction faction, ScoreReason reason) {
        actionFacts.insert(gameId, eraNumber, playerId, faction, reason, null, null);
    }

    void upsertActivistDeclaration(ActivistDeclarationRecorded declaration) {
        activistDeclarationJpaRepository.insertIfAbsent(
                UUID.randomUUID(),
                declaration.gameId(),
                declaration.eraNumber(),
                declaration.playerId(),
                declaration.mode().name(),
                declaration.targetEventId(),
                declaration.targetOutcomeId());
    }

    void recordRevisionistAction(
            UUID gameId, int eraNumber, UUID playerId, SpecialAction action, UUID targetEventId, UUID targetOutcomeId) {
        revisionistActionJpaRepository.insertIfAbsent(
                UUID.randomUUID(), gameId, eraNumber, playerId, action.name(), targetEventId, targetOutcomeId);
    }

    void recordFulfillmentDeclaration(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
        fulfillmentDeclarationJpaRepository.insertIfAbsent(
                UUID.randomUUID(), gameId, eraNumber, playerId, targetEventId);
    }

    void recordStabilize(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
        stabilizeJpaRepository.insertIfAbsent(UUID.randomUUID(), gameId, eraNumber, playerId, targetEventId);
    }
}
