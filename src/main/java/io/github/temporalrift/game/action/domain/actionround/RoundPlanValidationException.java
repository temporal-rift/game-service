package io.github.temporalrift.game.action.domain.actionround;

/** A submitted slot cannot be accepted under the current round rules. */
public class RoundPlanValidationException extends RuntimeException {
    private final RoundPlan.Slot slot;

    public RoundPlanValidationException(RoundPlan.Slot slot, String message) {
        super(message);
        this.slot = slot;
    }

    public RoundPlanValidationException(RoundPlan.Slot slot, RuntimeException cause) {
        super(cause.getMessage(), cause);
        this.slot = slot;
    }

    public RoundPlan.Slot slot() {
        return slot;
    }
}
