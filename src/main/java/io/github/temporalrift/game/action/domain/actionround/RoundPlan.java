package io.github.temporalrift.game.action.domain.actionround;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

/** The actor's original private choices, preserved for exact receipt replay. */
public record RoundPlan(UUID planId, UUID playerId, Card card, Special special) {

    public RoundPlan {
        Objects.requireNonNull(planId);
        Objects.requireNonNull(playerId);
    }

    public record Card(
            UUID cardInstanceId,
            UUID targetEventId,
            List<UUID> targetEventIds,
            UUID sourceOutcomeId,
            UUID targetOutcomeId,
            UUID targetPlayerId,
            List<SlotTarget> nullifyTargets,
            CardCategory disguiseCategory) {
        public Card {
            Objects.requireNonNull(cardInstanceId);
            targetEventIds = targetEventIds == null
                    ? null
                    : targetEventIds.stream().sorted().toList();
            nullifyTargets = nullifyTargets == null
                    ? null
                    : nullifyTargets.stream()
                            .sorted(Comparator.comparing(SlotTarget::playerId).thenComparing(SlotTarget::slot))
                            .toList();
        }
    }

    public record Special(SpecialAction specialAction, UUID targetEventId, UUID targetOutcomeId, UUID targetPlayerId) {
        public Special {
            Objects.requireNonNull(specialAction);
        }
    }

    public enum Slot {
        CARD,
        SPECIAL
    }

    public record SlotTarget(UUID playerId, Slot slot) {
        public SlotTarget {
            Objects.requireNonNull(playerId);
            Objects.requireNonNull(slot);
        }
    }
}
