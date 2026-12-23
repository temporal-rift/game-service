package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.context.ActionScoringFact;
import io.github.temporalrift.game.scoring.domain.context.AnnihilationFact;
import io.github.temporalrift.game.scoring.domain.context.ChainScoringFact;
import io.github.temporalrift.game.scoring.domain.context.ClearedLinkFact;
import io.github.temporalrift.game.scoring.domain.context.CorruptCorrelationFact;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContext;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContextNotFoundException;
import io.github.temporalrift.game.scoring.domain.context.EventOutcomeFact;
import io.github.temporalrift.game.scoring.domain.context.FulfillmentDeclarationFact;
import io.github.temporalrift.game.scoring.domain.context.MimicCopyFact;
import io.github.temporalrift.game.scoring.domain.context.ParadoxCascadeScoringFact;
import io.github.temporalrift.game.scoring.domain.context.PlayerFaction;
import io.github.temporalrift.game.scoring.domain.context.StabilizeFact;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.ForesightRulesPort;
import io.github.temporalrift.game.shared.domain.model.Faction;

/**
 * Assembles an era's scoring context from the recorded facts. Facts that score once across eras — chain, action and
 * paradox-cascade facts — are claimed here: read under lock and marked consumed in the caller's transaction.
 */
@Component
class EraScoringContextLoader {

    private final ScoringContextPlayerJpaRepository playerJpaRepository;
    private final ScoringContextChainFactJpaRepository chainFactJpaRepository;
    private final ScoringContextActionFactJpaRepository actionFactJpaRepository;
    private final ScoringContextParadoxCascadeFactJpaRepository paradoxCascadeFactJpaRepository;
    private final ScoringContextEventOutcomeJpaRepository eventOutcomeJpaRepository;
    private final ScoringTimelineOutcomeInboxJpaRepository outcomeInboxJpaRepository;
    private final ScoringContextAnnihilatedOutcomeJpaRepository annihilatedOutcomeJpaRepository;
    private final ScoringContextFulfillmentDeclarationJpaRepository fulfillmentDeclarationJpaRepository;
    private final ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository;
    private final ScoringContextStabilizeJpaRepository stabilizeJpaRepository;
    private final ScoringContextMimicCopyJpaRepository mimicCopyJpaRepository;
    private final ScoringContextClearedLinkJpaRepository clearedLinkJpaRepository;
    private final ForesightRulesPort foresightRules;
    private final EraResolutionBarrierStore barrier;

    EraScoringContextLoader(
            ScoringContextPlayerJpaRepository playerJpaRepository,
            ScoringContextChainFactJpaRepository chainFactJpaRepository,
            ScoringContextActionFactJpaRepository actionFactJpaRepository,
            ScoringContextParadoxCascadeFactJpaRepository paradoxCascadeFactJpaRepository,
            ScoringContextEventOutcomeJpaRepository eventOutcomeJpaRepository,
            ScoringTimelineOutcomeInboxJpaRepository outcomeInboxJpaRepository,
            ScoringContextAnnihilatedOutcomeJpaRepository annihilatedOutcomeJpaRepository,
            ScoringContextFulfillmentDeclarationJpaRepository fulfillmentDeclarationJpaRepository,
            ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository,
            ScoringContextStabilizeJpaRepository stabilizeJpaRepository,
            ScoringContextMimicCopyJpaRepository mimicCopyJpaRepository,
            ScoringContextClearedLinkJpaRepository clearedLinkJpaRepository,
            ForesightRulesPort foresightRules,
            EraResolutionBarrierStore barrier) {
        this.playerJpaRepository = playerJpaRepository;
        this.chainFactJpaRepository = chainFactJpaRepository;
        this.actionFactJpaRepository = actionFactJpaRepository;
        this.paradoxCascadeFactJpaRepository = paradoxCascadeFactJpaRepository;
        this.eventOutcomeJpaRepository = eventOutcomeJpaRepository;
        this.outcomeInboxJpaRepository = outcomeInboxJpaRepository;
        this.annihilatedOutcomeJpaRepository = annihilatedOutcomeJpaRepository;
        this.fulfillmentDeclarationJpaRepository = fulfillmentDeclarationJpaRepository;
        this.corruptCorrelationJpaRepository = corruptCorrelationJpaRepository;
        this.stabilizeJpaRepository = stabilizeJpaRepository;
        this.mimicCopyJpaRepository = mimicCopyJpaRepository;
        this.clearedLinkJpaRepository = clearedLinkJpaRepository;
        this.foresightRules = foresightRules;
        this.barrier = barrier;
    }

    EraScoringContext load(UUID gameId, int eraNumber) {
        // Serialize scoring across eras before reading the game's previously penalized events.
        playerJpaRepository.lockScoring("era-scoring:" + gameId);
        var players = playerJpaRepository.findAllByGameId(gameId).stream()
                .map(entity -> new PlayerFaction(entity.getPlayerId(), Faction.valueOf(entity.getFaction())))
                .toList();
        if (players.isEmpty()) {
            throw new EraScoringContextNotFoundException(gameId, eraNumber);
        }

        var annihilationFacts = annihilationFacts(gameId, eraNumber);
        var eventOutcomes = eventOutcomeFacts(gameId, eraNumber);
        var manifest = barrier.chainFactEventIds(gameId, eraNumber);
        var chainFacts = claimChainFacts(gameId, eraNumber, manifest);
        var actionFacts = claimActionFacts(gameId, eraNumber);
        var fulfillmentDeclarations = fulfillmentDeclarations(gameId, eraNumber);
        var corruptCorrelations = corruptCorrelations(gameId, eraNumber);
        // Read before this era's cascade rows are marked consumed below, so it reflects only strictly earlier eras.
        var priorCascadePenaltyEventIds =
                Set.copyOf(paradoxCascadeFactJpaRepository.findDistinctConsumedAffectedEventIds(gameId));
        var paradoxCascadeFacts = claimParadoxCascadeFacts(gameId, eraNumber);

        return new EraScoringContext(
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
                stabilizeFacts(gameId, eraNumber),
                mimicCopies(gameId, eraNumber),
                clearedLinks(gameId, eraNumber, manifest));
    }

    boolean missingChainFacts(UUID gameId, int eraNumber) {
        var manifest = barrier.chainFactEventIds(gameId, eraNumber);
        if (manifest == null || manifest.isEmpty()) {
            return false;
        }
        // Read claims first so a concurrent commit cannot make a late receipt look lost.
        var claimed = manifest.stream().filter(barrier::claimed).toList();
        var missing = new HashSet<>(manifest);
        chainFactJpaRepository.findAllById(manifest).stream()
                .filter(row -> gameId.equals(row.getGameId()) && row.getEraNumber() == eraNumber && !row.isConsumed())
                .forEach(row -> missing.remove(row.getId()));
        clearedLinkJpaRepository
                .findAllByGameIdAndEraNumber(gameId, eraNumber)
                .forEach(row -> missing.removeAll(row.receipts()));
        if (!missing.isEmpty() && !barrier.scored(gameId, eraNumber)) {
            for (var id : claimed) {
                if (missing.contains(id)) {
                    throw new IllegalStateException("Claimed chain event without a matching receipt. Reconcile game "
                            + gameId + " era " + eraNumber + " event " + id);
                }
            }
        }
        return !missing.isEmpty();
    }

    private List<ChainScoringFact> claimChainFacts(UUID gameId, int eraNumber, List<UUID> manifest) {
        var unconsumed = chainFactJpaRepository.findAllByGameIdAndConsumedFalseWithLock(gameId).stream()
                .filter(row -> manifest == null || (row.getEraNumber() == eraNumber && manifest.contains(row.getId())))
                .toList();
        var facts = unconsumed.stream()
                .map(entity -> new ChainScoringFact(
                        entity.getPlayerId(),
                        entity.getChainId(),
                        ScoreReason.valueOf(entity.getReason()),
                        entity.getEraNumber()))
                .toList();
        unconsumed.forEach(entity -> entity.setConsumed(true));
        chainFactJpaRepository.saveAll(unconsumed);
        return facts;
    }

    private List<ActionScoringFact> claimActionFacts(UUID gameId, int eraNumber) {
        var unconsumed = actionFactJpaRepository.findAllUnconsumedWithLock(gameId, eraNumber);
        var facts = unconsumed.stream()
                .map(entity -> new ActionScoringFact(
                        entity.getPlayerId(),
                        Faction.valueOf(entity.getFaction()),
                        ScoreReason.valueOf(entity.getReason()),
                        entity.getTargetEventId(),
                        entity.getTargetOutcomeId()))
                .toList();
        unconsumed.forEach(entity -> entity.setConsumed(true));
        actionFactJpaRepository.saveAll(unconsumed);
        return facts;
    }

    List<UUID> pendingCascadeEventIds(UUID gameId, int eraNumber) {
        return paradoxCascadeFactJpaRepository.pendingEventIds(gameId, eraNumber);
    }

    private List<ParadoxCascadeScoringFact> claimParadoxCascadeFacts(UUID gameId, int eraNumber) {
        var events = barrier.terminalEventIds(gameId, eraNumber, EraResolutionCompleted.TerminalState.CASCADED);
        if (events.isEmpty()) {
            return List.of();
        }
        var unconsumed = paradoxCascadeFactJpaRepository.findPendingWithLock(gameId, eraNumber, events);
        var facts = unconsumed.stream()
                .map(entity -> new ParadoxCascadeScoringFact(
                        entity.getParadoxId(),
                        entity.getAffectedEventId(),
                        entity.getDetonatedByPlayerIds(),
                        entity.getEraNumber()))
                .toList();
        unconsumed.forEach(entity -> entity.setConsumed(true));
        paradoxCascadeFactJpaRepository.saveAll(unconsumed);
        return facts;
    }

    private List<EventOutcomeFact> eventOutcomeFacts(UUID gameId, int eraNumber) {
        var writtenEvents = eventOutcomeJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber);
        if (writtenEvents.isEmpty()) {
            return List.of();
        }

        Map<UUID, UUID> winningOutcomesByEvent =
                outcomeInboxJpaRepository.findAllByGameIdAndEraNumberOrderByEventIdAsc(gameId, eraNumber).stream()
                        .collect(Collectors.toMap(
                                ScoringTimelineOutcomeInboxJpaEntity::getEventId,
                                ScoringTimelineOutcomeInboxJpaEntity::getWinningOutcomeId));

        var keptWritings = keptWritingEventIds(writtenEvents);
        return writtenEvents.stream()
                .map(written -> keptWritings.contains(written.getEventId())
                        ? new EventOutcomeFact(
                                written.getEventId(),
                                winningOutcomesByEvent.get(written.getEventId()),
                                written.getWrittenOutcomeId(),
                                written.getWrittenRoundNumber())
                        : new EventOutcomeFact(
                                written.getEventId(), winningOutcomesByEvent.get(written.getEventId()), null, null))
                .toList();
    }

    /**
     * Only the Prophet's earliest writings of the era, up to the shared cap, are writings at all; timeline-service
     * applies the same cap. Applied here, by write round, so the result does not depend on the order the facts
     * arrived in. A writing whose round is unknown sorts last.
     */
    private Set<UUID> keptWritingEventIds(List<ScoringContextEventOutcomeJpaEntity> events) {
        return events.stream()
                .filter(event -> event.getWrittenOutcomeId() != null)
                .sorted(Comparator.comparing(
                        ScoringContextEventOutcomeJpaEntity::getWrittenRoundNumber,
                        Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(foresightRules.writingsPerEra())
                .map(ScoringContextEventOutcomeJpaEntity::getEventId)
                .collect(Collectors.toUnmodifiableSet());
    }

    // A stalled event carries into the next era without a winner and its erasures are cleared on carry, so
    // annihilations on a STALLED terminal score nothing. Filtered here so the evaluator only ever sees scorable facts.
    private List<AnnihilationFact> annihilationFacts(UUID gameId, int eraNumber) {
        var stalledEventIds = barrier.terminalEventIds(gameId, eraNumber, EraResolutionCompleted.TerminalState.STALLED);
        return annihilatedOutcomeJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(entity -> !stalledEventIds.contains(entity.getEventId()))
                .map(entity -> new AnnihilationFact(
                        entity.getEventId(),
                        entity.getOutcomeId(),
                        entity.getPlayerId(),
                        entity.getRoundNumber(),
                        entity.isErased(),
                        entity.isWasLeading()))
                .toList();
    }

    private List<FulfillmentDeclarationFact> fulfillmentDeclarations(UUID gameId, int eraNumber) {
        return fulfillmentDeclarationJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .map(entity -> new FulfillmentDeclarationFact(entity.getPlayerId(), entity.getTargetEventId()))
                .toList();
    }

    private List<CorruptCorrelationFact> corruptCorrelations(UUID gameId, int eraNumber) {
        return corruptCorrelationJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .map(entity -> new CorruptCorrelationFact(
                        entity.getCorruptingPlayerId(),
                        entity.getTargetPlayerId(),
                        entity.getCardInstanceId(),
                        entity.getTargetEventId(),
                        entity.getSourceOutcomeId(),
                        entity.getTargetOutcomeId(),
                        entity.getTookEffect()))
                .toList();
    }

    // A Stabilize costs its player only when its event resolved; one on an event that cascaded anyway is free.
    // Filtered here so the evaluator only ever sees chargeable facts.
    private List<StabilizeFact> stabilizeFacts(UUID gameId, int eraNumber) {
        var resolvedEventIds =
                barrier.terminalEventIds(gameId, eraNumber, EraResolutionCompleted.TerminalState.OUTCOME_APPLIED);
        return stabilizeJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(entity -> resolvedEventIds.contains(entity.getTargetEventId()))
                .map(entity -> new StabilizeFact(entity.getPlayerId(), entity.getTargetEventId()))
                .toList();
    }

    private List<MimicCopyFact> mimicCopies(UUID gameId, int eraNumber) {
        return mimicCopyJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .map(entity -> MimicCopyFact.fromResolution(
                        entity.getPlayerId(),
                        entity.getTargetEventId(),
                        entity.getTargetOutcomeId(),
                        entity.isCopied(),
                        entity.isTookEffect()))
                .toList();
    }

    private List<ClearedLinkFact> clearedLinks(UUID gameId, int eraNumber, List<UUID> manifest) {
        return clearedLinkJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(row -> manifest == null || row.receipts().stream().anyMatch(manifest::contains))
                .map(entity -> new ClearedLinkFact(
                        entity.getPlayerId(), entity.getChainId(), entity.getEventId(), entity.getOutcomeId()))
                .toList();
    }
}
