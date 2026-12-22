package io.github.temporalrift.game.scoring.domain.context;

import java.util.UUID;

/** Whether a player's Mimic on the named outcome qualifies as an effective copy. */
public record MimicCopyFact(UUID playerId, UUID targetEventId, UUID targetOutcomeId, boolean effective) {

    /** A copy is effective only if it copied another player's transfer and moved the outcome's weight. */
    public static MimicCopyFact fromResolution(
            UUID playerId, UUID targetEventId, UUID targetOutcomeId, boolean copied, boolean tookEffect) {
        return new MimicCopyFact(playerId, targetEventId, targetOutcomeId, copied && tookEffect);
    }
}
