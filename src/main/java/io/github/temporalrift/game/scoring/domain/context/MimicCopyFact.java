package io.github.temporalrift.game.scoring.domain.context;

import java.util.UUID;

/** What one Mimic by {@code playerId} on the named outcome copied in its round. */
public record MimicCopyFact(
        UUID playerId, UUID targetEventId, UUID targetOutcomeId, boolean copied, boolean tookEffect) {

    /** Whether this Mimic copied another player's transfer to the outcome and the copy moved its weight. */
    public boolean effective() {
        return copied && tookEffect;
    }
}
