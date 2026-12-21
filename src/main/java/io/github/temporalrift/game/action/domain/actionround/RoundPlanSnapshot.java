package io.github.temporalrift.game.action.domain.actionround;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

/** A snapshot of one actor's accepted choices, including the authoritative hand card and declaration. */
public record RoundPlanSnapshot(
        UUID playerId, UUID planId, Card card, RoundPlan.Special special, Declaration declaration) {
    public record Card(
            UUID cardInstanceId,
            UUID targetEventId,
            UUID sourceOutcomeId,
            UUID targetOutcomeId,
            UUID targetPlayerId,
            List<UUID> targetEventIds,
            List<RoundPlan.SlotTarget> nullifyTargets,
            CardCategory disguiseCategory,
            CardType cardType,
            CardGrade grade) {}

    public record Declaration(SpecialAction mode, UUID targetEventId, UUID targetOutcomeId) {}

    public static RoundPlanSnapshot fromRound(ActionRound round, UUID playerId) {
        var plan = round.acceptedPlans().stream()
                .filter(candidate -> candidate.playerId().equals(playerId))
                .findFirst()
                .orElse(null);
        var card = round.submittedActions().stream()
                .filter(action -> action.playerId().equals(playerId))
                .filter(SubmittedAction.CardAction.class::isInstance)
                .map(SubmittedAction.CardAction.class::cast)
                .findFirst()
                .map(action -> new Card(
                        action.cardInstanceId(),
                        action.targetEventId(),
                        action.sourceOutcomeId(),
                        action.targetOutcomeId(),
                        action.targetPlayerId(),
                        action.targetEventIds(),
                        plan == null ? null : plan.card().nullifyTargets(),
                        action.disguiseCategory(),
                        action.cardType(),
                        action.grade()))
                .orElse(null);
        var declaration = round.submittedActions().stream()
                .filter(action -> action.playerId().equals(playerId))
                .filter(SubmittedAction.SpecialActionSubmission.class::isInstance)
                .map(SubmittedAction.SpecialActionSubmission.class::cast)
                .filter(action -> action.specialAction() == SpecialAction.RALLY
                        || action.specialAction() == SpecialAction.MOMENTUM)
                .findFirst()
                .map(action ->
                        new Declaration(action.specialAction(), action.targetEventId(), action.targetOutcomeId()))
                .orElse(null);
        return new RoundPlanSnapshot(
                playerId, plan == null ? null : plan.planId(), card, plan == null ? null : plan.special(), declaration);
    }
}
