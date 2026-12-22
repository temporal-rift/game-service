package io.github.temporalrift.game.action.domain.actionround;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import io.github.temporalrift.game.action.domain.event.ActionRoundPassed;
import io.github.temporalrift.game.action.domain.event.ActionRoundStarted;
import io.github.temporalrift.game.action.domain.event.ActorRoundPlanLocked;
import io.github.temporalrift.game.action.domain.event.PlayerSkipped;
import io.github.temporalrift.game.action.domain.event.RoundParticipantReady;
import io.github.temporalrift.game.action.domain.event.RoundPlanAccepted;
import io.github.temporalrift.game.action.domain.event.RoundResolutionRequested;
import io.github.temporalrift.game.shared.domain.AggregateRoot;
import io.github.temporalrift.game.shared.domain.event.ActionRoundClosed;
import io.github.temporalrift.game.shared.domain.event.ForesightPrepared;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;

public class ActionRound extends AggregateRoot {

    public static final String AGGREGATE_TYPE = "ActionRound";

    private final UUID id;
    private final UUID gameId;
    private final int eraNumber;
    private final int roundNumber;
    private final int timerSeconds;
    private final ActionMode actionMode;
    private final Instant deadline;
    private final List<RoundPlan> acceptedPlans;
    private final List<UUID> pendingPlayerIds;
    private final List<SubmittedAction> submittedActions;
    private final List<UUID> passedPlayerIds;
    private RoundStatus status;
    private String closedReason;

    public ActionRound(UUID id, ActionRoundConfig config, List<UUID> pendingPlayerIds) {
        this(id, config, ActionRoundParticipants.pending(pendingPlayerIds));
    }

    public ActionRound(UUID id, ActionRoundConfig config, ActionRoundParticipants participants) {
        this.id = Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(config, "config must not be null");
        this.gameId = config.gameId();
        this.eraNumber = config.eraNumber();
        this.roundNumber = config.roundNumber();
        this.timerSeconds = config.timerSeconds();
        this.actionMode = config.actionMode();
        this.deadline = config.deadline();
        this.pendingPlayerIds = new ArrayList<>(participants.pendingPlayerIds());
        this.submittedActions = new ArrayList<>(participants.submittedActions());
        this.acceptedPlans = new ArrayList<>();
        if (actionMode == ActionMode.SINGLE_SLOT) {
            this.submittedActions.forEach(action -> this.pendingPlayerIds.remove(action.playerId()));
        }
        this.passedPlayerIds = new ArrayList<>();
        this.status = RoundStatus.OPEN;
        this.closedReason = null;
        registerEvent(new ActionRoundStarted(
                gameId, eraNumber, roundNumber, timerSeconds, List.copyOf(this.pendingPlayerIds)));
        // participants.submittedActions() carry Activist RALLY/MOMENTUM declarations made and validated
        // earlier, by RecordActivistDeclarationCommandHandler against ActivistEraStateRepository, before
        // this round existed — round 1 replays them as already-submitted so the player isn't asked again.
        // submit() is skipped deliberately: SpecialActionSubmission.validate() rejects RALLY/MOMENTUM
        // unconditionally (see its switch), since a declaration is never made through submit().
        if (actionMode == ActionMode.SINGLE_SLOT) {
            this.submittedActions.forEach(
                    action -> registerEvent(action.toPlayedEvent(gameId, eraNumber, roundNumber)));
        }
    }

    private ActionRound(UUID id, ActionRoundConfig config, PersistedState state) {
        this.id = id;
        this.gameId = config.gameId();
        this.eraNumber = config.eraNumber();
        this.roundNumber = config.roundNumber();
        this.timerSeconds = config.timerSeconds();
        this.actionMode = config.actionMode();
        this.deadline = config.deadline();
        this.status = state.status();
        this.closedReason = state.closedReason();
        this.pendingPlayerIds = new ArrayList<>(state.pendingPlayerIds());
        this.submittedActions = new ArrayList<>(state.submittedActions());
        this.passedPlayerIds = new ArrayList<>(state.passedPlayerIds());
        this.acceptedPlans = new ArrayList<>(state.acceptedPlans());
    }

    public static ActionRound reconstitute(UUID id, ActionRoundConfig config, PersistedState state) {
        return new ActionRound(id, config, state);
    }

    /** The mutable, persisted part of an {@code ActionRound}'s state, as loaded from storage. */
    public record PersistedState(
            RoundStatus status,
            String closedReason,
            List<UUID> pendingPlayerIds,
            List<SubmittedAction> submittedActions,
            List<UUID> passedPlayerIds,
            List<RoundPlan> acceptedPlans) {

        public PersistedState(
                RoundStatus status,
                String closedReason,
                List<UUID> pendingPlayerIds,
                List<SubmittedAction> submittedActions,
                List<UUID> passedPlayerIds) {
            this(status, closedReason, pendingPlayerIds, submittedActions, passedPlayerIds, List.of());
        }

        public PersistedState(
                RoundStatus status,
                String closedReason,
                List<UUID> pendingPlayerIds,
                List<SubmittedAction> submittedActions) {
            this(status, closedReason, pendingPlayerIds, submittedActions, List.of());
        }
    }

    /**
     * Accepts one player's submission for this round. {@code ActionRound} enforces only round-level
     * invariants (open, not a duplicate submission); the submission validates its own fields via
     * {@link SubmittedAction#validate(int, int)}. Cross-aggregate eligibility (faction allows this special,
     * player is not jammed) is the caller's responsibility — {@code ActionRound} has no visibility into
     * {@code PlayerState} to verify those itself.
     */
    public boolean submit(SubmittedAction action) {
        requireLegacyMode();
        if (this.status != RoundStatus.OPEN) {
            throw new ActionRoundClosedException();
        }
        if (!this.pendingPlayerIds.contains(action.playerId())) {
            throw new DuplicateSubmissionException(action.playerId());
        }
        action.validate(eraNumber, roundNumber);

        pendingPlayerIds.remove(action.playerId());
        submittedActions.add(action);
        registerEvent(action.toPlayedEvent(gameId, eraNumber, roundNumber));

        return allSubmitted();
    }

    /**
     * Accepts one player's explicit pass: it consumes their slot exactly like a submission, so it counts
     * toward closing the round early, but records no action and spends no card. Jam does not restrict it.
     * The private {@link ActionRoundPassed} is registered; publicly the pass surfaces only at close, as a skip.
     */
    public boolean pass(UUID playerId) {
        requireLegacyMode();
        Objects.requireNonNull(playerId, "playerId must not be null");
        if (this.status != RoundStatus.OPEN) {
            throw new ActionRoundClosedException();
        }
        if (!this.pendingPlayerIds.contains(playerId)) {
            throw new DuplicateSubmissionException(playerId);
        }

        pendingPlayerIds.remove(playerId);
        passedPlayerIds.add(playerId);
        registerEvent(new ActionRoundPassed(gameId, eraNumber, roundNumber, playerId));

        return allSubmitted();
    }

    private void requireLegacyMode() {
        if (actionMode != ActionMode.SINGLE_SLOT) {
            throw new RoundPlanConflictException("Use the round plan endpoint for this game");
        }
    }

    /** Checks replay before cutoff and pending-seat checks; the caller holds the round write lock. */
    public boolean isAcceptedReplay(RoundPlan plan, Instant now) {
        if (actionMode != ActionMode.TWO_SLOT) {
            throw new RoundPlanConflictException("This game uses single-slot actions");
        }
        var accepted = acceptedPlans.stream()
                .filter(existing -> existing.playerId().equals(plan.playerId()))
                .findFirst();
        if (accepted.isPresent()) {
            if (accepted.get().equals(plan)) {
                return true;
            }
            throw new RoundPlanConflictException("An action plan is already locked for this round");
        }
        if (status != RoundStatus.OPEN || !now.isBefore(deadline) || !pendingPlayerIds.contains(plan.playerId())) {
            throw new RoundPlanConflictException("This round no longer accepts your plan");
        }
        return false;
    }

    public void acceptPlan(
            RoundPlan plan,
            SubmittedAction.CardAction card,
            SubmittedAction.SpecialActionSubmission special,
            Instant now) {
        if (isAcceptedReplay(plan, now)) {
            return;
        }
        validateResolvedSlots(plan, card, special);
        if (card != null) {
            submittedActions.add(card);
        }
        if (special != null) {
            submittedActions.add(special);
        }
        if (submittedActions.stream().noneMatch(action -> action.playerId().equals(plan.playerId()))) {
            passedPlayerIds.add(plan.playerId());
        }
        pendingPlayerIds.remove(plan.playerId());
        acceptedPlans.add(plan);
        registerEvent(new ActorRoundPlanLocked(
                gameId, eraNumber, roundNumber, RoundPlanSnapshot.fromRound(this, plan.playerId())));
        registerEvent(new RoundParticipantReady(gameId, eraNumber, roundNumber, plan.playerId()));
        registerEvent(new RoundPlanAccepted(gameId, eraNumber, roundNumber, plan.playerId()));
    }

    private void validateResolvedSlots(
            RoundPlan plan, SubmittedAction.CardAction card, SubmittedAction.SpecialActionSubmission special) {
        if ((card == null) != (plan.card() == null) || (special == null) != (plan.special() == null)) {
            throw new IllegalArgumentException("The resolved slots must match the submitted plan");
        }
        if (card != null
                && (!card.playerId().equals(plan.playerId())
                        || !card.cardInstanceId().equals(plan.card().cardInstanceId()))) {
            throw new IllegalArgumentException("The card must belong to the submitting actor and plan");
        }
        if (special != null
                && (!special.playerId().equals(plan.playerId())
                        || special.specialAction() != plan.special().specialAction())) {
            throw new IllegalArgumentException("The special must belong to the submitting actor and plan");
        }
        if (special != null
                && submittedActions.stream()
                        .anyMatch(action -> action.playerId().equals(plan.playerId()))) {
            throw new RoundPlanConflictException("The declaration already occupies the special slot");
        }
        if (card != null) {
            card.validate(eraNumber, roundNumber);
        }
        if (special != null) {
            if (plan.special().foresightMode() == null
                    || plan.special().foresightMode().writes()) {
                special.validate(eraNumber, roundNumber);
            }
        }
    }

    public ActionMode actionMode() {
        return actionMode;
    }

    public Instant deadline() {
        return deadline;
    }

    public List<RoundPlan> acceptedPlans() {
        return List.copyOf(acceptedPlans);
    }

    public Set<RoundPlan.SlotTarget> cancelledSlots() {
        return acceptedPlans.stream()
                .filter(plan -> plan.card() != null && plan.card().nullifyTargets() != null)
                .flatMap(plan -> plan.card().nullifyTargets().stream())
                .filter(target -> submittedActions.stream()
                        .anyMatch(action ->
                                action.playerId().equals(target.playerId()) && slotOf(action) == target.slot()))
                .collect(Collectors.toUnmodifiableSet());
    }

    private static RoundPlan.Slot slotOf(SubmittedAction action) {
        return action instanceof SubmittedAction.CardAction ? RoundPlan.Slot.CARD : RoundPlan.Slot.SPECIAL;
    }

    public List<SubmittedAction> liveActions() {
        if (actionMode == ActionMode.TWO_SLOT) {
            var cancelled = cancelledSlots();
            return submittedActions.stream()
                    .filter(action -> !cancelled.contains(new RoundPlan.SlotTarget(action.playerId(), slotOf(action))))
                    .toList();
        }
        var cancelled = RoundCancellation.cancelledPlayerIds(submittedActions);
        return submittedActions.stream()
                .filter(action -> !cancelled.contains(action.playerId()))
                .toList();
    }

    public CloseOutcome close(String closedReason) {
        if (this.status != RoundStatus.OPEN) {
            return new CloseOutcome.AlreadyClosing();
        }
        this.closedReason = closedReason;

        // CLOSING is not the concurrency guard.
        // The pessimistic lock in tryClose already prevents two transactions from reaching this line simultaneously.
        // The two-step exists solely to make close() a no-op if called twice on the same in-memory instance,
        // the second call hits the status check above and returns AlreadyClosing without re-registering events.
        // Never persisted — save() writes CLOSED after this returns.
        status = RoundStatus.CLOSING;
        // A pass resolves as the same neutral skip a timer expiry produces: passers and timed-out players
        // are merged into one list, ordered by id alone so its order cannot tell the two apart.
        var skippedPlayerIds = Stream.concat(passedPlayerIds.stream(), pendingPlayerIds.stream())
                .filter(playerId -> actionMode == ActionMode.SINGLE_SLOT
                        || submittedActions.stream()
                                .noneMatch(action -> action.playerId().equals(playerId)))
                .sorted()
                .toList();
        skippedPlayerIds.forEach(
                skippedId -> registerEvent(new PlayerSkipped(gameId, eraNumber, roundNumber, skippedId, closedReason)));
        pendingPlayerIds.clear();

        status = RoundStatus.CLOSED;
        if (actionMode == ActionMode.TWO_SLOT) {
            registerEvent(freeze(skippedPlayerIds));
            recordPreparation();
        }
        liveActions().stream()
                .map(action -> action.scoringFact(gameId, eraNumber, roundNumber))
                .flatMap(Optional::stream)
                .forEach(this::registerEvent);
        registerEvent(
                new ActionRoundClosed(gameId, eraNumber, roundNumber, closedReason, this.submittedActions.size()));

        return new CloseOutcome.Closed(skippedPlayerIds);
    }

    private void recordPreparation() {
        var mask = cancelledSlots();
        for (var plan : acceptedPlans()) {
            var choice = plan.special();
            if (choice == null
                    || choice.foresightMode() == null
                    || mask.contains(new RoundPlan.SlotTarget(plan.playerId(), RoundPlan.Slot.SPECIAL))) {
                continue;
            }
            var reservation = choice.reservation();
            if (choice.foresightMode().previews() || reservation != null) {
                registerEvent(new ForesightPrepared(
                        gameId(),
                        eraNumber(),
                        plan.playerId(),
                        reservation == null
                                ? null
                                : new ObjectiveState.Reservation(
                                        reservation.catalogEventId(), reservation.outcomeIndex())));
            }
        }
    }

    private RoundResolutionRequested freeze(List<UUID> skippedPlayerIds) {
        var players = Stream.of(
                        acceptedPlans.stream().map(RoundPlan::playerId),
                        submittedActions.stream().map(SubmittedAction::playerId),
                        skippedPlayerIds.stream())
                .flatMap(stream -> stream)
                .distinct()
                .sorted()
                .toList();
        var plans = players.stream()
                .map(playerId -> RoundPlanSnapshot.fromRound(this, playerId))
                .toList();
        var mask = cancelledSlots().stream()
                .sorted(Comparator.comparing(RoundPlan.SlotTarget::playerId).thenComparing(RoundPlan.SlotTarget::slot))
                .toList();
        return new RoundResolutionRequested(gameId, eraNumber, roundNumber, plans, mask);
    }

    private boolean allSubmitted() {
        return pendingPlayerIds.isEmpty();
    }

    public UUID id() {
        return id;
    }

    public UUID gameId() {
        return gameId;
    }

    public int eraNumber() {
        return eraNumber;
    }

    public int roundNumber() {
        return roundNumber;
    }

    public List<UUID> pendingPlayerIds() {
        return Collections.unmodifiableList(pendingPlayerIds);
    }

    public List<SubmittedAction> submittedActions() {
        return Collections.unmodifiableList(submittedActions);
    }

    public List<UUID> passedPlayerIds() {
        return Collections.unmodifiableList(passedPlayerIds);
    }

    public RoundStatus status() {
        return status;
    }

    public int timerSeconds() {
        return timerSeconds;
    }

    public String closedReason() {
        return closedReason;
    }
}
