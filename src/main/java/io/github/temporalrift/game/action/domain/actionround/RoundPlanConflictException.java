package io.github.temporalrift.game.action.domain.actionround;

/** A round plan conflicts with the pinned mode, deadline or an existing commitment. */
public class RoundPlanConflictException extends RuntimeException {
    public RoundPlanConflictException(String message) {
        super(message);
    }
}
