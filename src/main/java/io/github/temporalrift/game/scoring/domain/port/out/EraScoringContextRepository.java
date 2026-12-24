package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.scoring.domain.context.EraScoringContext;
import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationResolved;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

public interface EraScoringContextRepository {
    String TIMELINE_CONSUMER = "scoring.timeline-events";

    EraScoringContext getRequired(UUID gameId, int eraNumber);

    int expectedOutcomeCount(UUID gameId, int eraNumber);

    void upsertPlayerFaction(UUID gameId, UUID playerId, Faction faction);

    void upsertExpectedOutcomeCount(UUID gameId, int eraNumber, int expectedOutcomeCount);

    void recordChainFact(UUID envelopeId, UUID gameId, UUID playerId, UUID chainId, ScoreReason reason, int eraNumber);

    void recordParadoxCascadeFact(
            UUID gameId, int eraNumber, UUID paradoxId, UUID affectedEventId, List<UUID> detonatedByPlayerIds);

    /**
     * Records a Foresight writing played in {@code roundNumber}. The writing from the earliest round stands for the
     * era; a later-round, same-round or redelivered writing leaves it unchanged, whatever the delivery order.
     */
    void upsertWrittenOutcome(UUID gameId, int eraNumber, int roundNumber, UUID eventId, UUID outcomeId, UUID playerId);

    /** Records a timeline-confirmed Annihilate once per game, era, target, and acting player. */
    void recordAnnihilation(AnnihilationResolved resolution);

    /** Records what one Mimic copied, once per player, round and target. */
    void recordMimicCopy(MimicCopyResolved copy);

    /** Records a Weaver's pending link that cleared without a miss, once per chain and target. */
    void recordClearedLink(UUID envelopeId, ChainLinkInvalidated link);

    void recordActionFact(UUID gameId, int eraNumber, UUID playerId, Faction faction, ScoreReason reason);

    void upsertActivistDeclaration(ActivistDeclarationRecorded declaration);

    void saveEraResolutionCompleted(EraResolutionCompleted resolution);

    boolean eraResolutionCompleted(UUID gameId, int eraNumber);

    List<PendingEraScoringCompletion> findResolvedErasNotYetScored();

    List<EraResolutionCompleted.TerminalResolution> terminalResolutions(UUID gameId, int eraNumber);

    boolean missingChainFacts(UUID gameId, int eraNumber);

    boolean missingActionFacts(UUID gameId, int eraNumber, boolean requireCopy);

    enum Receipt {
        ACTION,
        MIMIC;

        public String consumer(UUID gameId, int eraNumber) {
            return TIMELINE_CONSUMER + "." + name() + "." + gameId + "." + eraNumber;
        }
    }

    List<UUID> pendingCascadeEventIds(UUID gameId, int eraNumber);

    List<ActivistDeclarationResolved> resolveActivistDeclarations(UUID gameId, int eraNumber);

    boolean activistDeclarationsResolved(UUID gameId, int eraNumber);

    boolean actionFactsReady(UUID gameId, int eraNumber);

    void markActionFactsReady(UUID gameId, int eraNumber);

    void recordRevisionistAction(
            UUID gameId, int eraNumber, UUID playerId, SpecialAction action, UUID targetEventId, UUID targetOutcomeId);

    void resolveRevisionistActions(UUID gameId, int eraNumber);

    boolean revisionistActionsResolved(UUID gameId, int eraNumber);

    void recordFulfillmentDeclaration(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId);

    /** Records a player's Stabilize on an event this era, once per player and event. */
    void recordStabilize(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId);

    /**
     * Persists a candidate Corrupt fact with {@code tookEffect} unset — see
     * {@code scoring_context_corrupt_correlation}'s migration and {@code EraScoreEvaluator.eraserDecisions}.
     * Does not by itself drive a score credit until {@link #confirmCorruptInversion} is called.
     */
    void recordCorruptCorrelation(
            UUID gameId, int eraNumber, EraActionFactsFinalized.CorruptCorrelationFact correlation);

    /**
     * Confirms whether a previously recorded Corrupt correlation's inversion actually took effect (a Seal can void
     * it), unlocking {@code CORRUPTED_OPPONENT_CARD} for the corrupting player. Driven by the timeline-owned
     * {@code CorruptInversionConfirmed} fact via {@link #confirmCorruptInversionForTarget}.
     */
    void confirmCorruptInversion(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID cardInstanceId, boolean tookEffect);

    /**
     * Confirms a Corrupt correlation by its authoritative target coordinates, as carried by the timeline-owned
     * confirmation. Corrupt is once-per-era budgeted, so at most one correlation per corrupting player per era
     * exists; matching on target coordinates disambiguates redelivery without requiring the card identity.
     */
    void confirmCorruptInversionForTarget(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID targetEventId, boolean tookEffect);
}
