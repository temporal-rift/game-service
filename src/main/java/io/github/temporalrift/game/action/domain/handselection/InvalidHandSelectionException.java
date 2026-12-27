package io.github.temporalrift.game.action.domain.handselection;

public class InvalidHandSelectionException extends RuntimeException {
    public InvalidHandSelectionException() {
        super("Select the required number of distinct cards from the pending deal");
    }
}
