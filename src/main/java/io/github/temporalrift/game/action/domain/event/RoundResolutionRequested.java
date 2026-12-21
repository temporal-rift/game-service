package io.github.temporalrift.game.action.domain.event;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.action.domain.actionround.RoundPlan.SlotTarget;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanSnapshot;

/** Complete immutable input for the restricted timeline settlement channel. */
public record RoundResolutionRequested(
        UUID gameId, int eraNumber, int roundNumber, List<RoundPlanSnapshot> plans, List<SlotTarget> cancelledSlots) {
    public RoundResolutionRequested {
        plans = List.copyOf(plans);
        cancelledSlots = List.copyOf(cancelledSlots);
    }
}
