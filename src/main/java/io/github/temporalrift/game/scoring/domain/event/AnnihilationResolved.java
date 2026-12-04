package io.github.temporalrift.game.scoring.domain.event;

import java.util.UUID;

/**
 * A timeline-confirmed Annihilate. One that chain protection blocked had no effect, so it erased nothing: {@code
 * erased} is false whenever {@code blockedByChainProtection} is true.
 */
public record AnnihilationResolved(
        UUID gameId,
        int eraNumber,
        int roundNumber,
        UUID annihilatingPlayerId,
        UUID targetEventId,
        UUID targetOutcomeId,
        boolean erased,
        boolean wasLeading,
        boolean blockedByChainProtection) {

    public AnnihilationResolved {
        erased = erased && !blockedByChainProtection;
    }

    /** An Annihilate that chain protection did not block. */
    public AnnihilationResolved(
            UUID gameId,
            int eraNumber,
            int roundNumber,
            UUID annihilatingPlayerId,
            UUID targetEventId,
            UUID targetOutcomeId,
            boolean erased,
            boolean wasLeading) {
        this(
                gameId,
                eraNumber,
                roundNumber,
                annihilatingPlayerId,
                targetEventId,
                targetOutcomeId,
                erased,
                wasLeading,
                false);
    }
}
