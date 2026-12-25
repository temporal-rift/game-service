package io.github.temporalrift.game.action.domain.actionround;

import java.time.Instant;
import java.util.UUID;

/** Builds plans for tests that focus on what happens after acceptance. */
public final class RoundPlans {
    public static final Instant DEADLINE = Instant.parse("2099-01-01T00:00:00Z");

    private RoundPlans() {}

    public static void pass(ActionRound round, UUID player) {
        round.acceptPlan(
                new RoundPlan(UUID.randomUUID(), player, null, null),
                null,
                null,
                round.deadline().minusSeconds(1));
    }

    public static void accept(ActionRound round, SubmittedAction action) {
        switch (action) {
            case SubmittedAction.CardAction card -> acceptCard(round, card, RoundPlan.Slot.SPECIAL);
            case SubmittedAction.SpecialActionSubmission special -> {
                var choice = new RoundPlan.Special(
                        special.specialAction(),
                        special.targetEventId(),
                        special.targetOutcomeId(),
                        special.targetPlayerId());
                round.acceptPlan(
                        new RoundPlan(UUID.randomUUID(), special.playerId(), null, choice),
                        null,
                        special,
                        round.deadline().minusSeconds(1));
            }
        }
    }

    public static void acceptCard(ActionRound round, SubmittedAction.CardAction card, RoundPlan.Slot targetSlot) {
        var targets = card.targetPlayerIds() == null
                ? null
                : card.targetPlayerIds().stream()
                        .map(id -> new RoundPlan.SlotTarget(id, targetSlot))
                        .toList();
        var choice = new RoundPlan.Card(
                card.cardInstanceId(),
                card.targetEventId(),
                card.targetEventIds(),
                card.sourceOutcomeId(),
                card.targetOutcomeId(),
                card.targetPlayerId(),
                targets,
                card.disguiseCategory());
        round.acceptPlan(
                new RoundPlan(UUID.randomUUID(), card.playerId(), choice, null),
                card,
                null,
                round.deadline().minusSeconds(1));
    }
}
