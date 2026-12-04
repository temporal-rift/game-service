package io.github.temporalrift.game.scoring.domain.placement;

import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/**
 * One seat's place in one era.
 *
 * @param seatNumber the seat's position at the table, or null when the game predates seat numbers
 * @param eraAward the match points this era awarded the seat
 * @param matchPoints the seat's match points over every era up to and including this one
 */
public record EraStanding(
        UUID playerId,
        Integer seatNumber,
        int eraScore,
        boolean eligible,
        MatchPoints eraAward,
        MatchPoints matchPoints) {

    public EraStanding {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(eraAward, "eraAward must not be null");
        Objects.requireNonNull(matchPoints, "matchPoints must not be null");
        if (!eligible && !eraAward.equals(MatchPoints.ZERO)) {
            throw new IllegalArgumentException("an ineligible seat is awarded no match points");
        }
    }
}
