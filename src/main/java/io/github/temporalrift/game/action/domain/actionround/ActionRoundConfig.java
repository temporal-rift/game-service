package io.github.temporalrift.game.action.domain.actionround;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ActionMode;

/** The fixed identity and timing parameters of an {@link ActionRound}. */
public record ActionRoundConfig(
        UUID gameId, int eraNumber, int roundNumber, int timerSeconds, ActionMode actionMode, Instant deadline) {

    public ActionRoundConfig(UUID gameId, int eraNumber, int roundNumber, int timerSeconds) {
        this(gameId, eraNumber, roundNumber, timerSeconds, ActionMode.SINGLE_SLOT, null);
    }

    public ActionRoundConfig {
        Objects.requireNonNull(gameId, "gameId must not be null");
        Objects.requireNonNull(actionMode, "actionMode must not be null");
        if (actionMode == ActionMode.TWO_SLOT) {
            Objects.requireNonNull(deadline, "deadline must not be null");
        }
    }
}
