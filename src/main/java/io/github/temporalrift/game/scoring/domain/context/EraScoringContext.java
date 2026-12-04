package io.github.temporalrift.game.scoring.domain.context;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record EraScoringContext(
        UUID gameId,
        int eraNumber,
        List<PlayerFaction> players,
        List<EventOutcomeFact> eventOutcomes,
        List<ActionScoringFact> actionFacts,
        List<ChainScoringFact> chainFacts,
        List<AnnihilationFact> annihilationFacts,
        List<FulfillmentDeclarationFact> fulfillmentDeclarations,
        List<CorruptCorrelationFact> corruptCorrelations,
        List<ParadoxCascadeScoringFact> paradoxCascadeFacts,
        Set<UUID> priorCascadePenaltyEventIds,
        List<StabilizeFact> stabilizeFacts,
        List<MimicCopyFact> mimicCopies,
        List<ClearedLinkFact> clearedLinks) {

    /** A context with no Mimic copy fact and no cleared link. */
    public EraScoringContext(
            UUID gameId,
            int eraNumber,
            List<PlayerFaction> players,
            List<EventOutcomeFact> eventOutcomes,
            List<ActionScoringFact> actionFacts,
            List<ChainScoringFact> chainFacts,
            List<AnnihilationFact> annihilationFacts,
            List<FulfillmentDeclarationFact> fulfillmentDeclarations,
            List<CorruptCorrelationFact> corruptCorrelations,
            List<ParadoxCascadeScoringFact> paradoxCascadeFacts,
            Set<UUID> priorCascadePenaltyEventIds,
            List<StabilizeFact> stabilizeFacts) {
        this(
                gameId,
                eraNumber,
                players,
                eventOutcomes,
                actionFacts,
                chainFacts,
                annihilationFacts,
                fulfillmentDeclarations,
                corruptCorrelations,
                paradoxCascadeFacts,
                priorCascadePenaltyEventIds,
                stabilizeFacts,
                List.of(),
                List.of());
    }

    /** A context in which nobody played Stabilize this era. */
    public EraScoringContext(
            UUID gameId,
            int eraNumber,
            List<PlayerFaction> players,
            List<EventOutcomeFact> eventOutcomes,
            List<ActionScoringFact> actionFacts,
            List<ChainScoringFact> chainFacts,
            List<AnnihilationFact> annihilationFacts,
            List<FulfillmentDeclarationFact> fulfillmentDeclarations,
            List<CorruptCorrelationFact> corruptCorrelations,
            List<ParadoxCascadeScoringFact> paradoxCascadeFacts,
            Set<UUID> priorCascadePenaltyEventIds) {
        this(
                gameId,
                eraNumber,
                players,
                eventOutcomes,
                actionFacts,
                chainFacts,
                annihilationFacts,
                fulfillmentDeclarations,
                corruptCorrelations,
                paradoxCascadeFacts,
                priorCascadePenaltyEventIds,
                List.of());
    }

    public EraScoringContext {
        Objects.requireNonNull(gameId, "gameId must not be null");
        Objects.requireNonNull(players, "players must not be null");
        Objects.requireNonNull(eventOutcomes, "eventOutcomes must not be null");
        Objects.requireNonNull(actionFacts, "actionFacts must not be null");
        Objects.requireNonNull(chainFacts, "chainFacts must not be null");
        Objects.requireNonNull(annihilationFacts, "annihilationFacts must not be null");
        Objects.requireNonNull(fulfillmentDeclarations, "fulfillmentDeclarations must not be null");
        Objects.requireNonNull(corruptCorrelations, "corruptCorrelations must not be null");
        Objects.requireNonNull(paradoxCascadeFacts, "paradoxCascadeFacts must not be null");
        Objects.requireNonNull(priorCascadePenaltyEventIds, "priorCascadePenaltyEventIds must not be null");
        Objects.requireNonNull(stabilizeFacts, "stabilizeFacts must not be null");
        Objects.requireNonNull(mimicCopies, "mimicCopies must not be null");
        Objects.requireNonNull(clearedLinks, "clearedLinks must not be null");
        players = List.copyOf(players);
        eventOutcomes = List.copyOf(eventOutcomes);
        actionFacts = List.copyOf(actionFacts);
        chainFacts = List.copyOf(chainFacts);
        annihilationFacts = List.copyOf(annihilationFacts);
        fulfillmentDeclarations = List.copyOf(fulfillmentDeclarations);
        corruptCorrelations = List.copyOf(corruptCorrelations);
        paradoxCascadeFacts = List.copyOf(paradoxCascadeFacts);
        priorCascadePenaltyEventIds = Set.copyOf(priorCascadePenaltyEventIds);
        stabilizeFacts = List.copyOf(stabilizeFacts);
        mimicCopies = List.copyOf(mimicCopies);
        clearedLinks = List.copyOf(clearedLinks);
    }

    /** Whether an annihilation this era erased {@code outcomeId} of {@code eventId}. */
    public boolean wasErased(UUID eventId, UUID outcomeId) {
        return annihilationFacts.stream()
                .anyMatch(fact -> fact.erased()
                        && fact.eventId().equals(eventId)
                        && fact.outcomeId().equals(outcomeId));
    }

    /** Whether a Mimic by {@code playerId} on the named outcome copied a transfer that took effect. */
    public boolean mimicCopyTookEffect(UUID playerId, UUID eventId, UUID outcomeId) {
        return mimicCopies.stream()
                .filter(MimicCopyFact::effective)
                .anyMatch(fact -> fact.playerId().equals(playerId)
                        && fact.targetEventId().equals(eventId)
                        && fact.targetOutcomeId().equals(outcomeId));
    }

    /** Whether {@code annihilation} erased its event's written outcome at or after the writing. */
    public boolean isShielded(AnnihilationFact annihilation) {
        Objects.requireNonNull(annihilation, "annihilation must not be null");
        return eventOutcomes.stream().anyMatch(event -> event.shields(annihilation));
    }

    /** Whether {@code eventId}'s writing expired this era because a shielded erasure removed its written outcome. */
    public boolean isWritingShielded(UUID eventId) {
        Objects.requireNonNull(eventId, "eventId must not be null");
        return eventOutcomes.stream()
                .filter(event -> event.eventId().equals(eventId))
                .anyMatch(event -> annihilationFacts.stream().anyMatch(event::shields));
    }
}
