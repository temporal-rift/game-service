package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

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
import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.context.PlayerFaction;
import io.github.temporalrift.game.scoring.domain.context.StabilizeFact;
import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ForesightRulesPort;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationResolved;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

@Component
class EraScoringContextRepositoryAdapter implements EraScoringContextRepository {

    private static final Logger log = LoggerFactory.getLogger(EraScoringContextRepositoryAdapter.class);

    private final ScoringContextPlayerJpaRepository playerJpaRepository;
    private final ScoringContextEraOutcomeExpectationJpaRepository eraOutcomeExpectationJpaRepository;
    private final ScoringContextChainFactJpaRepository chainFactJpaRepository;
    private final ScoringContextEventOutcomeJpaRepository eventOutcomeJpaRepository;
    private final ScoringContextAnnihilatedOutcomeJpaRepository annihilatedOutcomeJpaRepository;
    private final ScoringTimelineOutcomeInboxJpaRepository outcomeInboxJpaRepository;
    private final ScoringContextActionFactsReadyJpaRepository actionFactsReadyJpaRepository;
    private final ScoringContextActivistDeclarationJpaRepository activistDeclarationJpaRepository;
    private final ScoringContextActionFactJpaRepository actionFactJpaRepository;
    private final ScoringContextRevisionistActionJpaRepository revisionistActionJpaRepository;
    private final ScoringTimelineResolutionBarrierJpaRepository resolutionBarrierJpaRepository;
    private final ScoringContextFulfillmentDeclarationJpaRepository fulfillmentDeclarationJpaRepository;
    private final ScoringContextStabilizeJpaRepository stabilizeJpaRepository;
    private final ScoringContextMimicCopyJpaRepository mimicCopyJpaRepository;
    private final ScoringContextClearedLinkJpaRepository clearedLinkJpaRepository;
    private final ForesightRulesPort foresightRules;
    private final ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository;
    private final ScoringContextCorruptPendingConfirmationJpaRepository corruptPendingConfirmationJpaRepository;
    private final ScoringContextParadoxCascadeFactJpaRepository paradoxCascadeFactJpaRepository;
    private final ObjectMapper objectMapper;

    EraScoringContextRepositoryAdapter(
            ScoringContextPlayerJpaRepository playerJpaRepository,
            ScoringContextEraOutcomeExpectationJpaRepository eraOutcomeExpectationJpaRepository,
            ScoringContextChainFactJpaRepository chainFactJpaRepository,
            ScoringContextEventOutcomeJpaRepository eventOutcomeJpaRepository,
            ScoringContextAnnihilatedOutcomeJpaRepository annihilatedOutcomeJpaRepository,
            ScoringTimelineOutcomeInboxJpaRepository outcomeInboxJpaRepository,
            ScoringContextActionFactsReadyJpaRepository actionFactsReadyJpaRepository,
            ScoringContextActivistDeclarationJpaRepository activistDeclarationJpaRepository,
            ScoringContextActionFactJpaRepository actionFactJpaRepository,
            ScoringContextRevisionistActionJpaRepository revisionistActionJpaRepository,
            ScoringTimelineResolutionBarrierJpaRepository resolutionBarrierJpaRepository,
            ScoringContextFulfillmentDeclarationJpaRepository fulfillmentDeclarationJpaRepository,
            ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository,
            ScoringContextCorruptPendingConfirmationJpaRepository corruptPendingConfirmationJpaRepository,
            ScoringContextParadoxCascadeFactJpaRepository paradoxCascadeFactJpaRepository,
            ScoringContextStabilizeJpaRepository stabilizeJpaRepository,
            ScoringContextMimicCopyJpaRepository mimicCopyJpaRepository,
            ScoringContextClearedLinkJpaRepository clearedLinkJpaRepository,
            ForesightRulesPort foresightRules,
            ObjectMapper objectMapper) {
        this.playerJpaRepository = playerJpaRepository;
        this.eraOutcomeExpectationJpaRepository = eraOutcomeExpectationJpaRepository;
        this.chainFactJpaRepository = chainFactJpaRepository;
        this.eventOutcomeJpaRepository = eventOutcomeJpaRepository;
        this.annihilatedOutcomeJpaRepository = annihilatedOutcomeJpaRepository;
        this.outcomeInboxJpaRepository = outcomeInboxJpaRepository;
        this.actionFactsReadyJpaRepository = actionFactsReadyJpaRepository;
        this.activistDeclarationJpaRepository = activistDeclarationJpaRepository;
        this.actionFactJpaRepository = actionFactJpaRepository;
        this.revisionistActionJpaRepository = revisionistActionJpaRepository;
        this.resolutionBarrierJpaRepository = resolutionBarrierJpaRepository;
        this.fulfillmentDeclarationJpaRepository = fulfillmentDeclarationJpaRepository;
        this.corruptCorrelationJpaRepository = corruptCorrelationJpaRepository;
        this.corruptPendingConfirmationJpaRepository = corruptPendingConfirmationJpaRepository;
        this.paradoxCascadeFactJpaRepository = paradoxCascadeFactJpaRepository;
        this.stabilizeJpaRepository = stabilizeJpaRepository;
        this.mimicCopyJpaRepository = mimicCopyJpaRepository;
        this.clearedLinkJpaRepository = clearedLinkJpaRepository;
        this.foresightRules = foresightRules;
        this.objectMapper = objectMapper;
    }

    @Override
    @Transactional
    public EraScoringContext getRequired(UUID gameId, int eraNumber) {
        var players = playerJpaRepository.findAllByGameId(gameId).stream()
                .map(entity -> new PlayerFaction(entity.getPlayerId(), Faction.valueOf(entity.getFaction())))
                .toList();
        if (players.isEmpty()) {
            throw new EraScoringContextNotFoundException(gameId, eraNumber);
        }

        var stalledEventIds = stalledTerminalEventIds(gameId, eraNumber);
        var eventOutcomes = buildEventOutcomeFacts(gameId, eraNumber);

        var unconsumedChainFacts = chainFactJpaRepository.findAllByGameIdAndConsumedFalseWithLock(gameId);
        var chainFacts = unconsumedChainFacts.stream()
                .map(entity -> new ChainScoringFact(
                        entity.getPlayerId(),
                        entity.getChainId(),
                        ScoreReason.valueOf(entity.getReason()),
                        entity.getEraNumber()))
                .toList();
        unconsumedChainFacts.forEach(entity -> entity.setConsumed(true));
        chainFactJpaRepository.saveAll(unconsumedChainFacts);

        var unconsumedActionFacts = actionFactJpaRepository.findAllUnconsumedWithLock(gameId, eraNumber);
        var actionFacts = unconsumedActionFacts.stream()
                .map(entity -> new ActionScoringFact(
                        entity.getPlayerId(),
                        Faction.valueOf(entity.getFaction()),
                        ScoreReason.valueOf(entity.getReason()),
                        entity.getTargetEventId(),
                        entity.getTargetOutcomeId()))
                .toList();
        unconsumedActionFacts.forEach(entity -> entity.setConsumed(true));
        actionFactJpaRepository.saveAll(unconsumedActionFacts);

        // A stalled event carries into the next era without a winner and its erasures are cleared
        // on carry, so annihilations on a STALLED terminal score nothing. Filtered here so the
        // evaluator only ever sees scorable facts.
        var annihilationFacts = annihilatedOutcomeJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(entity -> !stalledEventIds.contains(entity.getEventId()))
                .map(entity -> new AnnihilationFact(
                        entity.getEventId(),
                        entity.getOutcomeId(),
                        entity.getPlayerId(),
                        entity.getRoundNumber(),
                        entity.isErased(),
                        entity.isWasLeading()))
                .toList();

        var fulfillmentDeclarations =
                fulfillmentDeclarationJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                        .map(entity -> new FulfillmentDeclarationFact(entity.getPlayerId(), entity.getTargetEventId()))
                        .toList();

        var corruptCorrelations =
                corruptCorrelationJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                        .map(entity -> new CorruptCorrelationFact(
                                entity.getCorruptingPlayerId(),
                                entity.getTargetPlayerId(),
                                entity.getCardInstanceId(),
                                entity.getTargetEventId(),
                                entity.getSourceOutcomeId(),
                                entity.getTargetOutcomeId(),
                                entity.getTookEffect()))
                        .toList();

        // Read before marking this era's rows consumed below, so it reflects only strictly earlier eras.
        var priorCascadePenaltyEventIds =
                Set.copyOf(paradoxCascadeFactJpaRepository.findDistinctConsumedAffectedEventIds(gameId));

        var unconsumedParadoxCascadeFacts =
                paradoxCascadeFactJpaRepository.findAllByGameIdAndConsumedFalseWithLock(gameId);
        var paradoxCascadeFacts = unconsumedParadoxCascadeFacts.stream()
                .map(entity -> new ParadoxCascadeScoringFact(
                        entity.getParadoxId(),
                        entity.getAffectedEventId(),
                        entity.getDetonatedByPlayerIds(),
                        entity.getEraNumber()))
                .toList();
        unconsumedParadoxCascadeFacts.forEach(entity -> entity.setConsumed(true));
        paradoxCascadeFactJpaRepository.saveAll(unconsumedParadoxCascadeFacts);

        // A Stabilize costs its player only when its event resolved; one on an event that cascaded anyway is free.
        // Filtered here so the evaluator only ever sees chargeable facts.
        var resolvedEventIds =
                terminalEventIds(gameId, eraNumber, EraResolutionCompleted.TerminalState.OUTCOME_APPLIED);
        var stabilizeFacts = stabilizeJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(entity -> resolvedEventIds.contains(entity.getTargetEventId()))
                .map(entity -> new StabilizeFact(entity.getPlayerId(), entity.getTargetEventId()))
                .toList();

        var mimicCopies = mimicCopyJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .map(entity -> new MimicCopyFact(
                        entity.getPlayerId(),
                        entity.getTargetEventId(),
                        entity.getTargetOutcomeId(),
                        entity.isCopied(),
                        entity.isTookEffect()))
                .toList();
        var clearedLinks = clearedLinkJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .map(entity -> new ClearedLinkFact(
                        entity.getPlayerId(), entity.getChainId(), entity.getEventId(), entity.getOutcomeId()))
                .toList();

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
                stabilizeFacts,
                mimicCopies,
                clearedLinks);
    }

    private Set<UUID> stalledTerminalEventIds(UUID gameId, int eraNumber) {
        return terminalEventIds(gameId, eraNumber, EraResolutionCompleted.TerminalState.STALLED);
    }

    private Set<UUID> terminalEventIds(UUID gameId, int eraNumber, EraResolutionCompleted.TerminalState state) {
        return resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .map(EraResolutionCompleted::terminalResolutions)
                .orElse(List.of())
                .stream()
                .filter(resolution -> resolution.terminalState() == state)
                .map(EraResolutionCompleted.TerminalResolution::eventId)
                .collect(Collectors.toUnmodifiableSet());
    }

    private List<EventOutcomeFact> buildEventOutcomeFacts(UUID gameId, int eraNumber) {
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
    public void recordChainFact(UUID gameId, UUID playerId, UUID chainId, ScoreReason reason, int eraNumber) {
        var entity = new ScoringContextChainFactJpaEntity();
        entity.setId(UUID.randomUUID());
        entity.setGameId(gameId);
        entity.setPlayerId(playerId);
        entity.setChainId(chainId);
        entity.setReason(reason.name());
        entity.setEraNumber(eraNumber);
        entity.setConsumed(false);
        chainFactJpaRepository.save(entity);
    }

    @Override
    public void recordParadoxCascadeFact(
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

    @Override
    // REQUIRES_NEW, not the default REQUIRED: onEraActionFactsFinalized calls this and then
    // markActionFactsReady/tryComplete() in the same @ApplicationModuleListener transaction. If
    // tryComplete() throws — e.g. a transient EraScoringContextNotFoundException while EventsDrawn's
    // own listener is still landing — that must not roll back a fact this method already wrote.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void upsertWrittenOutcome(
            UUID gameId, int eraNumber, int roundNumber, UUID eventId, UUID outcomeId, UUID playerId) {
        eventOutcomeJpaRepository.insertWrittenOutcomeIfEarliest(
                UUID.randomUUID(), gameId, eraNumber, roundNumber, eventId, outcomeId, playerId);
    }

    @Override
    @Transactional
    public void recordAnnihilation(AnnihilationResolved resolution) {
        annihilatedOutcomeJpaRepository.insertIfAbsent(UUID.randomUUID(), resolution);
    }

    @Override
    @Transactional
    public void recordMimicCopy(MimicCopyResolved copy) {
        mimicCopyJpaRepository.insertIfAbsent(UUID.randomUUID(), copy);
    }

    @Override
    @Transactional
    public void recordClearedLink(ChainLinkInvalidated link) {
        clearedLinkJpaRepository.insertIfAbsent(UUID.randomUUID(), link);
    }

    @Override
    @Transactional
    public void recordActionFact(UUID gameId, int eraNumber, UUID playerId, Faction faction, ScoreReason reason) {
        insertActionFact(gameId, eraNumber, playerId, faction, reason, null, null);
    }

    private void insertActionFact(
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

    @Override
    @Transactional
    public void upsertActivistDeclaration(ActivistDeclarationRecorded declaration) {
        activistDeclarationJpaRepository.insertIfAbsent(
                UUID.randomUUID(),
                declaration.gameId(),
                declaration.eraNumber(),
                declaration.playerId(),
                declaration.mode().name(),
                declaration.targetEventId(),
                declaration.targetOutcomeId());
    }

    @Override
    @Transactional
    public void saveEraResolutionCompleted(EraResolutionCompleted resolution) {
        resolutionBarrierJpaRepository.insertIfAbsent(
                UUID.randomUUID(),
                resolution.gameId(),
                resolution.eraNumber(),
                objectMapper.writeValueAsString(resolution));
    }

    @Override
    public boolean eraResolutionCompleted(UUID gameId, int eraNumber) {
        return resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .isPresent();
    }

    @Override
    public List<PendingEraScoringCompletion> findResolvedErasNotYetScored() {
        return resolutionBarrierJpaRepository.findResolvedErasNotYetScored().stream()
                .map(row -> new PendingEraScoringCompletion(row.getGameId(), row.getEraNumber()))
                .toList();
    }

    @Override
    public int requiredAppliedOutcomeCount(UUID gameId, int eraNumber) {
        return resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .map(EraResolutionCompleted::terminalResolutions)
                .map(resolutions -> (int) resolutions.stream()
                        .filter(resolution ->
                                resolution.terminalState() == EraResolutionCompleted.TerminalState.OUTCOME_APPLIED)
                        .count())
                .orElse(0);
    }

    @Override
    @Transactional
    public List<ActivistDeclarationResolved> resolveActivistDeclarations(UUID gameId, int eraNumber) {
        var terminalResolutions = resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .map(EraResolutionCompleted::terminalResolutions)
                .orElse(List.of());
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

    @Override
    public boolean activistDeclarationsResolved(UUID gameId, int eraNumber) {
        return !activistDeclarationJpaRepository.existsByGameIdAndEraNumberAndResolutionSucceededIsNull(
                gameId, eraNumber);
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
            insertActionFact(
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
        revisionistActionJpaRepository.insertIfAbsent(
                UUID.randomUUID(), gameId, eraNumber, playerId, action.name(), targetEventId, targetOutcomeId);
    }

    /**
     * Resolves recorded Rewrite and Mimic targets against the era terminal barrier. A player with no
     * recorded Rewrite has no eligible preference, so they receive neither the preference score nor the
     * miss penalty; a locked Rewrite whose event resolves with another outcome records the miss; a
     * cascaded or stalled target resolves without a score and without waiting for an outcome.
     */
    @Override
    @Transactional
    public void resolveRevisionistActions(UUID gameId, int eraNumber) {
        var terminalResolutions = resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .map(EraResolutionCompleted::terminalResolutions)
                .orElse(List.of());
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
                            .ifPresent(reason -> insertActionFact(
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

    @Override
    public boolean revisionistActionsResolved(UUID gameId, int eraNumber) {
        return !revisionistActionJpaRepository.existsByGameIdAndEraNumberAndResolvedIsNull(gameId, eraNumber);
    }

    @Override
    // REQUIRES_NEW for the same reason as upsertWrittenOutcome above:
    // onEraActionFactsFinalized calls this and then markActionFactsReady/tryComplete() in the same
    // listener transaction. If tryComplete() throws, that must not roll back a declaration this
    // method already wrote.
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFulfillmentDeclaration(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
        fulfillmentDeclarationJpaRepository.insertIfAbsent(
                UUID.randomUUID(), gameId, eraNumber, playerId, targetEventId);
    }

    @Override
    @Transactional
    public void recordStabilize(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
        stabilizeJpaRepository.insertIfAbsent(UUID.randomUUID(), gameId, eraNumber, playerId, targetEventId);
    }

    /**
     * Serializes the confirm/record pair on the corrupting player's scoring row. The two methods run
     * in separate transactions, so ordering alone still strands a row when they overlap under read
     * committed: each side cannot see the other's uncommitted row. Holding this write lock until
     * commit closes that window; it spans a single row per call, so it cannot deadlock, and the row
     * itself exists since faction assignment, long before any Corrupt can be played.
     */
    private void lockCorruptPlayer(UUID gameId, UUID corruptingPlayerId) {
        playerJpaRepository.findByGameIdAndPlayerIdWithLock(gameId, corruptingPlayerId);
    }

    @Override
    @Transactional
    public void recordCorruptCorrelation(
            UUID gameId, int eraNumber, EraActionFactsFinalized.CorruptCorrelationFact correlation) {
        lockCorruptPlayer(gameId, correlation.corruptingPlayerId());
        corruptCorrelationJpaRepository.insertIfAbsent(UUID.randomUUID(), gameId, eraNumber, correlation);
        // A per-round confirmation routinely arrives before the final-round bundle records this row
        // (rounds 1-2 confirm against a correlation written only at round 3 close). Merge any pending
        // confirmation now so the credit is not lost; the pending row is consumed exactly once.
        corruptPendingConfirmationJpaRepository
                .findByGameIdAndEraNumberAndCorruptingPlayerIdAndTargetEventId(
                        gameId, eraNumber, correlation.corruptingPlayerId(), correlation.targetEventId())
                .ifPresent(pending -> {
                    corruptCorrelationJpaRepository.confirmInversionForTarget(
                            gameId,
                            eraNumber,
                            correlation.corruptingPlayerId(),
                            correlation.targetEventId(),
                            pending.isTookEffect());
                    corruptPendingConfirmationJpaRepository.deletePending(
                            gameId, eraNumber, correlation.corruptingPlayerId(), correlation.targetEventId());
                });
    }

    @Override
    @Transactional
    public void confirmCorruptInversion(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID cardInstanceId, boolean tookEffect) {
        var updated = corruptCorrelationJpaRepository.confirmInversion(
                gameId, eraNumber, corruptingPlayerId, cardInstanceId, tookEffect);
        if (updated == 0) {
            // The confirmation arrived before its correlation row (recordCorruptCorrelation) was
            // written — e.g. redelivered ahead of the era's own final-round close. Nothing to update
            // yet; the correlation is not lost (recordCorruptCorrelation still inserts it), but this
            // confirmation itself has no row to attach to and is silently dropped, so surface it.
            log.warn(
                    "confirmCorruptInversion found no matching correlation for game {} era {} corrupting player {}"
                            + " card {} — confirmation dropped",
                    gameId,
                    eraNumber,
                    corruptingPlayerId,
                    cardInstanceId);
        }
    }

    @Override
    @Transactional
    public void confirmCorruptInversionForTarget(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID targetEventId, boolean tookEffect) {
        // Pending-first ordering under the player lock above: the insert precedes the update. If the
        // correlation row already committed, the update applies the value and the pending row is removed
        // again; if not, the pending row waits for recordCorruptCorrelation to merge it on insert.
        // Either side may redundantly apply the same value — both writes are idempotent.
        lockCorruptPlayer(gameId, corruptingPlayerId);
        corruptPendingConfirmationJpaRepository.insertIfAbsent(
                UUID.randomUUID(), gameId, eraNumber, corruptingPlayerId, targetEventId, tookEffect);
        var updated = corruptCorrelationJpaRepository.confirmInversionForTarget(
                gameId, eraNumber, corruptingPlayerId, targetEventId, tookEffect);
        if (updated > 0) {
            corruptPendingConfirmationJpaRepository.deletePending(gameId, eraNumber, corruptingPlayerId, targetEventId);
        } else {
            log.debug(
                    "confirmCorruptInversionForTarget stored a pending confirmation for game {} era {}"
                            + " corrupting player {} target event {}",
                    gameId,
                    eraNumber,
                    corruptingPlayerId,
                    targetEventId);
        }
    }
}
