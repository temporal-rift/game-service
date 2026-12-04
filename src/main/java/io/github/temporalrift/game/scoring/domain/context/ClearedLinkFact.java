package io.github.temporalrift.game.scoring.domain.context;

import java.util.UUID;

/** A Weaver's pending link that cleared in the era without confirming and was not a miss. */
public record ClearedLinkFact(UUID playerId, UUID chainId, UUID eventId, UUID outcomeId) {

    /** Whether {@code annihilation} erased the outcome this link named. */
    public boolean erasedBy(AnnihilationFact annihilation) {
        return annihilation.erased()
                && annihilation.eventId().equals(eventId)
                && annihilation.outcomeId().equals(outcomeId);
    }
}
