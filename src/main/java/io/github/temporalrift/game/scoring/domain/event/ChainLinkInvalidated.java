package io.github.temporalrift.game.scoring.domain.event;

import java.util.UUID;

/**
 * A Weaver's pending chain link cleared without confirming; {@code cause} says whether that was a miss.
 *
 * @param invalidatedEventId the event the cleared link named
 * @param invalidatedOutcomeId the outcome the cleared link named
 */
public record ChainLinkInvalidated(
        UUID gameId,
        int eraNumber,
        UUID chainId,
        UUID playerId,
        UUID invalidatedEventId,
        UUID invalidatedOutcomeId,
        Cause cause) {

    public enum Cause {
        RESOLVED_DIFFERENTLY,
        NO_WINNER,
        CHAIN_CONFLICT_CLEARED,
        ANNIHILATE_ABSORBED,
        GAME_ENDED,
        /** The linked outcome was annihilated while Chain Conflict detection is off; never a miss. */
        OUTCOME_ANNIHILATED,
        /** A cause this version does not know; never a miss. */
        UNKNOWN
    }

    /** Only a link whose event resolved to another winner is a miss; every other clear is not the Weaver's fault. */
    public boolean isMiss() {
        return cause == Cause.RESOLVED_DIFFERENTLY;
    }
}
