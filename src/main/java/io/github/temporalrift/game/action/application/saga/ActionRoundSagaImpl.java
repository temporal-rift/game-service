package io.github.temporalrift.game.action.application.saga;

import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import java.time.Clock;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.action.application.ActionRoundEventPublication;
import io.github.temporalrift.game.action.application.SpecialActionAvailabilityReporter;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundParticipants;
import io.github.temporalrift.game.action.domain.actionround.CloseOutcome;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistEraState;
import io.github.temporalrift.game.action.domain.activisterastate.ProbabilityInfluenceSignature;
import io.github.temporalrift.game.action.domain.event.ActionEventPayload;
import io.github.temporalrift.game.action.domain.event.ActionRoundTimerExpired;
import io.github.temporalrift.game.action.domain.event.ExposeBehaviorChanged;
import io.github.temporalrift.game.action.domain.event.ExposeSignatureRevealed;
import io.github.temporalrift.game.action.domain.event.HandCardIntercepted;
import io.github.temporalrift.game.action.domain.event.InfluenceTraced;
import io.github.temporalrift.game.action.domain.event.PlayerJammed;
import io.github.temporalrift.game.action.domain.event.RoundSummaryPublished;
import io.github.temporalrift.game.action.domain.event.RoundSummaryPublished.ActionSummary;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.FutureEventDefinitionPort;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.action.domain.saga.ActionRoundSagaState;
import io.github.temporalrift.game.action.domain.saga.ActionRoundSagaStatus;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CardDrawWeights;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.EntropyCoordinate;
import io.github.temporalrift.game.shared.domain.model.EntropyPurpose;
import io.github.temporalrift.game.shared.domain.model.IdentityKind;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionEntropy;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@Service
@ConditionalOnBean({ActionRoundRepository.class, PlayerStateRepository.class})
class ActionRoundSagaImpl implements ActionRoundSaga {

    private static final Logger log = LoggerFactory.getLogger(ActionRoundSagaImpl.class);

    private static final String CLOSE_REASON_ALL_SUBMITTED = "ALL_SUBMITTED";
    private static final String CLOSE_REASON_TIMER_EXPIRED = "TIMER_EXPIRED";
    private static final int SIGNATURE_REVEAL_ROUND_NUMBER = 2;

    private static final int FINAL_ROUND_NUMBER = 3;

    private final ActionRoundRepository actionRoundRepository;
    private final ActivistEraStateRepository activistEraStateRepository;
    private final PlayerStateRepository playerStateRepository;
    private final ActionEventPublisher actionEventPublisher;
    private final ActionRoundSagaStateManager stateManager;
    private final GameRulesPort gameRules;
    private final TraceResolver traceResolver;
    private final ActionRoundTimerRegistry timerRegistry;
    private final ExecutionEntropy entropy;
    private final SpecialActionAvailabilityReporter availabilityReporter;
    private final Clock clock;

    // Exactly one ExecutionEntropy bean is registered at runtime: the secure and the seeded implementations are
    // switched by mutually exclusive values of game.simulation.enabled, a condition static analysis cannot evaluate.
    @SuppressWarnings("java:S9352")
    ActionRoundSagaImpl(
            ActionRoundRepository actionRoundRepository,
            ActivistEraStateRepository activistEraStateRepository,
            PlayerStateRepository playerStateRepository,
            ActionEventPublisher actionEventPublisher,
            ActionRoundSagaStateManager stateManager,
            GameRulesPort gameRules,
            FutureEventDefinitionPort futureEventDefinitionPort,
            ActionRoundTimerRegistry timerRegistry,
            ExecutionEntropy entropy,
            SpecialActionAvailabilityReporter availabilityReporter,
            Clock clock) {
        this.actionRoundRepository = actionRoundRepository;
        this.activistEraStateRepository = activistEraStateRepository;
        this.playerStateRepository = playerStateRepository;
        this.actionEventPublisher = actionEventPublisher;
        this.stateManager = stateManager;
        this.gameRules = gameRules;
        this.traceResolver = new TraceResolver(actionRoundRepository, futureEventDefinitionPort);
        this.timerRegistry = timerRegistry;
        this.entropy = entropy;
        this.availabilityReporter = availabilityReporter;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = REQUIRES_NEW)
    public StartResult start(
            UUID gameId, int eraNumber, int roundNumber, List<UUID> playerIds, List<UUID> activePlayerIds) {
        if (activePlayerIds.isEmpty()) {
            throw new IllegalArgumentException("A round requires an active player");
        }
        var previous = stateManager.lockOpening(gameId, eraNumber, roundNumber);
        if (previous.isPresent()) {
            var existing = previous.orElseThrow();
            return new StartResult(existing.sagaId(), existing.timerExpiresAt(), false);
        }
        // Declaration handlers lock one player row before checking the Round-1 boundary. Locking
        // every player row here prevents a declaration from being accepted after we read it but
        // before the round is created: either this transaction sees it, or the handler sees Round 1.
        playerStateRepository.lockAllByGameId(gameId);
        var sagaId = UUID.randomUUID();
        var timerSeconds = gameRules.actionRoundTimerSeconds(playerIds.size());
        var timerExpiresAt = clock.instant().plusSeconds(timerSeconds);

        List<SubmittedAction> declaredActions = roundNumber == 1
                ? activistEraStateRepository.findDeclaredByGameIdAndEraNumber(gameId, eraNumber).stream()
                        .filter(state -> activePlayerIds.contains(state.activistPlayerId()))
                        .<SubmittedAction>map(state -> SubmittedAction.SpecialActionSubmission.activistDeclaration(
                                state.activistPlayerId(),
                                state.declarationMode(),
                                state.targetEventId(),
                                state.targetOutcomeId()))
                        .toList()
                : List.<SubmittedAction>of();
        stateManager.initWaiting(sagaId, gameId, eraNumber, roundNumber, activePlayerIds, timerExpiresAt);
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(gameId, eraNumber, roundNumber, timerSeconds, timerExpiresAt),
                new ActionRoundParticipants(activePlayerIds, declaredActions));
        actionRoundRepository.save(round);
        ActionRoundEventPublication.publish(round, actionEventPublisher, clock);
        availabilityReporter.report(gameId, eraNumber, roundNumber, activePlayerIds);
        return new StartResult(sagaId, timerExpiresAt);
    }

    @Override
    @Transactional(propagation = REQUIRES_NEW)
    public void handlePlayerSubmitted(UUID gameId, int eraNumber, int roundNumber, UUID playerId) {
        // A missing saga yields Optional.empty() and must never be treated as "all submitted": only an
        // existing saga whose pending list is now empty may trigger the ALL_SUBMITTED close.
        stateManager
                .markSubmitted(gameId, eraNumber, roundNumber, playerId)
                .filter(state -> state.pendingPlayerIds().isEmpty())
                .ifPresent(
                        state -> tryClose(state.sagaId(), gameId, eraNumber, roundNumber, CLOSE_REASON_ALL_SUBMITTED));
    }

    void handleTimerExpiry(UUID sagaId) {
        stateManager
                .findBySagaId(sagaId)
                .ifPresentOrElse(
                        this::closeExpiredRound,
                        () -> log.debug("handleTimerExpiry: saga {} not found (stale or duplicate fire)", sagaId));
    }

    private void closeExpiredRound(ActionRoundSagaState state) {
        if (state.status() == ActionRoundSagaStatus.COMPLETED) {
            log.debug("handleTimerExpiry: saga {} already COMPLETED", state.sagaId());
            return;
        }
        tryClose(state.sagaId(), state.gameId(), state.eraNumber(), state.roundNumber(), CLOSE_REASON_TIMER_EXPIRED);
    }

    private void tryClose(UUID sagaId, UUID gameId, int eraNumber, int roundNumber, String closeReason) {
        // markClosing joins this transaction, so CLOSING is never durably visible on its own — a
        // crash mid-close rolls everything back to WAITING and the timer sweep retries at expiry.
        // Its value is the saga-row lock it takes, which serializes concurrent closers before the
        // round lock.
        stateManager.markClosing(gameId, eraNumber, roundNumber);

        var round = actionRoundRepository
                .findByGameIdAndEraNumberAndRoundNumberWithLock(gameId, eraNumber, roundNumber)
                .orElseThrow(() -> new IllegalStateException(
                        "ActionRound not found for game " + gameId + " era " + eraNumber + " round " + roundNumber));

        var effectiveCloseReason = round.pendingPlayerIds().isEmpty() ? CLOSE_REASON_ALL_SUBMITTED : closeReason;
        var outcome = round.close(effectiveCloseReason);

        switch (outcome) {
            case CloseOutcome.AlreadyClosing _ -> {
                // Another path won the race and already moved the round out of OPEN. The saga still
                // needs to transition to COMPLETED so recovery does not retry forever.
                log.debug("tryClose: ActionRound {} already closing", round.id());
                stateManager.complete(gameId, eraNumber, roundNumber);
            }
            case CloseOutcome.Closed(var skippedPlayerIds) -> {
                if (effectiveCloseReason.equals(CLOSE_REASON_TIMER_EXPIRED)) {
                    actionEventPublisher.publish(DomainEventEnvelope.create(
                            round.id(),
                            ActionRound.AGGREGATE_TYPE,
                            gameId,
                            DomainEventEnvelope.SCHEMA_VERSION_V1,
                            new ActionRoundTimerExpired(gameId, eraNumber, roundNumber, skippedPlayerIds),
                            clock));
                }

                actionRoundRepository.save(round);
                ActionRoundEventPublication.publish(round, actionEventPublisher, clock);

                publishRoundSummary(round, gameId, eraNumber, roundNumber, skippedPlayerIds);

                var liveActions = RoundActions.live(round);
                publishTracedInfluence(round, gameId, eraNumber, roundNumber);
                // Must run before reconcileObscureState, while the Obscure flag still covers this round.
                publishInterceptedHands(round, liveActions, gameId, eraNumber, roundNumber);
                reconcileJamState(liveActions, gameId, eraNumber, roundNumber);
                reconcileObscureState(liveActions, gameId, roundNumber);

                if (roundNumber == SIGNATURE_REVEAL_ROUND_NUMBER) {
                    publishExposeSignatures(gameId, eraNumber, liveActions);
                }
                if (roundNumber == FINAL_ROUND_NUMBER) {
                    publishExposeBehaviorChanges(gameId, eraNumber, round);
                }

                stateManager.complete(gameId, eraNumber, roundNumber);
                // Best-effort: an all-submitted close no longer leaves the in-memory timer to fire
                // a pointless expiry later. If this transaction rolls back after the cancel, the
                // database sweep still closes the round at expiry.
                timerRegistry.cancel(sagaId);
            }
        }
    }

    private void publishRoundSummary(
            ActionRound round, UUID gameId, int eraNumber, int roundNumber, List<UUID> skippedPlayerIds) {
        // Summary publication is intentionally separate from aggregate domain events because it is a
        // projection-style public view of the round, not part of the aggregate's invariant changes.
        var summaries = Stream.concat(
                        round.submittedActions().stream()
                                .map(action -> new ActionSummary(
                                        action.playerId(),
                                        action.publicCategory().orElse(null),
                                        action.family(),
                                        false)),
                        skippedPlayerIds.stream().map(skippedId -> new ActionSummary(skippedId, null, null, true)))
                .toList();
        actionEventPublisher.publish(DomainEventEnvelope.create(
                round.id(),
                ActionRound.AGGREGATE_TYPE,
                gameId,
                DomainEventEnvelope.SCHEMA_VERSION_V1,
                new RoundSummaryPublished(gameId, eraNumber, roundNumber, summaries),
                clock));
    }

    private void reconcileJamState(List<SubmittedAction> liveActions, UUID gameId, int eraNumber, int roundNumber) {
        playerStateRepository.lockAllByGameId(gameId);
        var jammedPlayerIds = new LinkedHashSet<UUID>();
        if (roundNumber < FINAL_ROUND_NUMBER) {
            liveActions.stream()
                    .filter(SubmittedAction.CardAction.class::isInstance)
                    .map(SubmittedAction.CardAction.class::cast)
                    .filter(card -> card.cardType() == CardType.JAM)
                    .map(SubmittedAction.CardAction::targetPlayerId)
                    .forEach(jammedPlayerIds::add);
        }

        for (var playerState : playerStateRepository.findAllByGameId(gameId)) {
            var previouslyJammed = playerState.isJammed();
            var jammedForNextRound = jammedPlayerIds.contains(playerState.playerId());
            if (previouslyJammed) {
                playerState.clearJam();
            }
            if (jammedForNextRound) {
                playerState.applyJam();
            }
            if (previouslyJammed || jammedForNextRound) {
                playerStateRepository.save(playerState);
            }
            if (jammedForNextRound) {
                actionEventPublisher.publish(DomainEventEnvelope.create(
                        playerState.id(),
                        PlayerState.AGGREGATE_TYPE,
                        gameId,
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        new PlayerJammed(gameId, eraNumber, playerState.playerId(), roundNumber + 1),
                        clock));
            }
        }
    }

    private void reconcileObscureState(List<SubmittedAction> liveActions, UUID gameId, int roundNumber) {
        // Obscure covers exactly one following round and never crosses an era boundary, mirroring Jam's
        // lifecycle; Intercept at that round's close reads this flag to reveal a decoy hand instead of the
        // real one. Applied at round close (not at submit) so simultaneous
        // submissions in the closing round cannot observe a mid-round flag change. No separate lock:
        // reconcileJamState runs immediately before in the same transaction and already holds all rows.
        var obscuredPlayerIds =
                roundNumber < FINAL_ROUND_NUMBER ? RoundActions.obscureSubmitters(liveActions) : Set.<UUID>of();

        for (var playerState : playerStateRepository.findAllByGameId(gameId)) {
            var previouslyObscured = playerState.isObscured();
            var obscuredForNextRound = obscuredPlayerIds.contains(playerState.playerId());
            if (previouslyObscured) {
                playerState.clearObscure();
            }
            if (obscuredForNextRound) {
                playerState.applyObscure();
            }
            if (previouslyObscured || obscuredForNextRound) {
                playerStateRepository.save(playerState);
            }
        }
    }

    private void publishTracedInfluence(ActionRound round, UUID gameId, int eraNumber, int roundNumber) {
        for (var result : traceResolver.resolve(round)) {
            actionEventPublisher.publish(DomainEventEnvelope.create(
                    round.id(),
                    ActionRound.AGGREGATE_TYPE,
                    gameId,
                    DomainEventEnvelope.SCHEMA_VERSION_V1,
                    new InfluenceTraced(
                            gameId,
                            eraNumber,
                            roundNumber,
                            result.tracerPlayerId(),
                            result.targetEventId(),
                            result.influencerPlayerIds(),
                            result.mimicInfluencerPlayerIds()),
                    clock));
        }
    }

    private void publishInterceptedHands(
            ActionRound round, List<SubmittedAction> liveActions, UUID gameId, int eraNumber, int roundNumber) {
        var intercepts = liveActions.stream()
                .filter(SubmittedAction.CardAction.class::isInstance)
                .map(SubmittedAction.CardAction.class::cast)
                .filter(card -> card.cardType() == CardType.INTERCEPT)
                .toList();
        if (intercepts.isEmpty()) {
            return;
        }
        playerStateRepository.lockAllByGameId(gameId);
        var statesByPlayer = new HashMap<UUID, PlayerState>();
        for (var playerState : playerStateRepository.findAllByGameId(gameId)) {
            statesByPlayer.put(playerState.playerId(), playerState);
        }
        // One decoy hand per obscured target, shared by every Intercept resolving now, so comparing
        // two reveals cannot tell it apart from a real hand.
        var decoyHands = new HashMap<UUID, List<PlayerState.CardInstance>>();
        var revealedTargets = new LinkedHashSet<PlayerState>();
        var roundCoordinate = EntropyCoordinate.none().era(eraNumber).round(roundNumber);
        for (var intercept : intercepts) {
            var target = Optional.ofNullable(statesByPlayer.get(intercept.targetPlayerId()));
            var revealRandom = entropy.generator(
                    EntropyPurpose.INTERCEPT_REVEAL,
                    roundCoordinate.player(intercept.playerId()).subject(intercept.targetPlayerId()));
            var sample = target.map(state -> InterceptHandSampler.select(
                            state.isObscured()
                                    ? decoyHands.computeIfAbsent(
                                            state.playerId(), ignored -> decoyHand(state, roundCoordinate))
                                    : state.hand(),
                            intercept.grade(),
                            revealRandom))
                    .orElseGet(List::of);
            target.filter(state -> !state.isObscured()).ifPresent(state -> {
                state.markRevealed(sample);
                revealedTargets.add(state);
            });
            var revealed = sample.stream()
                    .map(card ->
                            new HandCardIntercepted.RevealedCard(card.cardInstanceId(), card.cardType(), card.grade()))
                    .toList();
            actionEventPublisher.publish(DomainEventEnvelope.create(
                    round.id(),
                    ActionRound.AGGREGATE_TYPE,
                    gameId,
                    DomainEventEnvelope.SCHEMA_VERSION_V1,
                    new HandCardIntercepted(
                            gameId, eraNumber, roundNumber, intercept.playerId(), intercept.targetPlayerId(), revealed),
                    clock));
        }
        revealedTargets.forEach(playerStateRepository::save);
    }

    private List<PlayerState.CardInstance> decoyHand(PlayerState target, EntropyCoordinate roundCoordinate) {
        var targetCoordinate = roundCoordinate.player(target.playerId());
        return InterceptHandSampler.decoyHand(
                target,
                cardDrawWeights(),
                entropy.generator(EntropyPurpose.INTERCEPT_DECOY, targetCoordinate),
                slot -> entropy.identity(IdentityKind.DECOY_CARD_INSTANCE, targetCoordinate.slot(slot)));
    }

    private CardDrawWeights cardDrawWeights() {
        return new CardDrawWeights(gameRules.cardCategoryWeights(), gameRules.cardGradeWeights());
    }

    private void publishExposeSignatures(UUID gameId, int eraNumber, List<SubmittedAction> liveActions) {
        var liveExposePlayerIds = liveActions.stream()
                .filter(SubmittedAction.SpecialActionSubmission.class::isInstance)
                .map(SubmittedAction.SpecialActionSubmission.class::cast)
                .filter(special -> special.specialAction() == SpecialAction.EXPOSE)
                .map(SubmittedAction.SpecialActionSubmission::playerId)
                .collect(Collectors.toSet());
        var exposedStates = activistEraStateRepository.findExposedByGameIdAndEraNumber(gameId, eraNumber).stream()
                .filter(state -> liveExposePlayerIds.contains(state.activistPlayerId()))
                .filter(state -> state.exposedSignature() != null)
                .toList();
        exposedStates.forEach(state -> actionEventPublisher.publish(DomainEventEnvelope.create(
                state.id(),
                ActivistEraState.AGGREGATE_TYPE,
                gameId,
                DomainEventEnvelope.SCHEMA_VERSION_V1,
                new ExposeSignatureRevealed(
                        gameId,
                        eraNumber,
                        SIGNATURE_REVEAL_ROUND_NUMBER,
                        state.activistPlayerId(),
                        state.exposedPlayerId(),
                        state.exposedSignature()),
                clock)));
    }

    private void publishExposeBehaviorChanges(UUID gameId, int eraNumber, ActionRound round3) {
        var exposedStates = activistEraStateRepository.findExposedByGameIdAndEraNumber(gameId, eraNumber);
        if (exposedStates.isEmpty()) {
            return;
        }
        var cancelledExposePlayerIds = actionRoundRepository
                .findByGameIdAndEraNumberAndRoundNumber(gameId, eraNumber, SIGNATURE_REVEAL_ROUND_NUMBER)
                .map(ActionRoundSagaImpl::cancelledSpecialPlayerIds)
                .orElseGet(Set::of);
        exposedStates.stream()
                .filter(state -> !cancelledExposePlayerIds.contains(state.activistPlayerId()))
                .forEach(state -> {
                    var responseSignature = uncancelledActions(round3)
                            .filter(action -> action.playerId().equals(state.exposedPlayerId()))
                            .findFirst()
                            .flatMap(ProbabilityInfluenceSignature::from);
                    if (responseSignature.isPresent() && state.recordExposeBehaviorChanged(responseSignature.get())) {
                        activistEraStateRepository.save(state);
                        DomainEventEnvelope<ActionEventPayload> envelope = DomainEventEnvelope.create(
                                state.id(),
                                ActivistEraState.AGGREGATE_TYPE,
                                gameId,
                                DomainEventEnvelope.SCHEMA_VERSION_V1,
                                new ExposeBehaviorChanged(
                                        gameId,
                                        eraNumber,
                                        FINAL_ROUND_NUMBER,
                                        state.activistPlayerId(),
                                        state.exposedPlayerId()),
                                clock);
                        actionEventPublisher.publish(envelope);
                    }
                });
    }

    private static Stream<SubmittedAction> uncancelledActions(ActionRound round) {
        return RoundActions.live(round).stream();
    }

    private static Set<UUID> cancelledSpecialPlayerIds(ActionRound round) {
        var live = round.liveActions();
        return round.submittedActions().stream()
                .filter(SubmittedAction.SpecialActionSubmission.class::isInstance)
                .filter(action -> !live.contains(action))
                .map(SubmittedAction::playerId)
                .collect(Collectors.toSet());
    }
}
