package io.github.temporalrift.game.shared.domain.event;

import java.util.UUID;

/**
 * A Prophet's Foresight declaration triggers a private reveal in Session.
 *
 * @param roundNumber the action round the Foresight was played in — the event's write round; at least 1, so a
 *     publication stored without it is refused rather than read as an earlier round than any Annihilate
 */
public record ForesightDeclared(
        UUID gameId, int eraNumber, int roundNumber, UUID eventId, UUID outcomeId, UUID playerId) {

    public ForesightDeclared {
        if (roundNumber < 1) {
            throw new IllegalArgumentException("Foresight roundNumber must be at least 1 but was " + roundNumber);
        }
    }
}
