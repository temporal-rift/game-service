package io.github.temporalrift.game.scoring.domain.placement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/**
 * Places one era's seats. A seat is eligible when it has not abandoned and scored at least 1 point in the era.
 * Eligible seats rank by era score; tied seats share the mean of the awards of the places they occupy, and a place
 * past the award list is worth 0.
 */
public final class EraPlacement {

    private EraPlacement() {}

    /**
     * @param seats every seat of the game
     * @param awards match points per place, best place first
     * @param earlierMatchPoints each seat's match points before this era; a missing seat has none
     * @return the standings in seat order
     */
    public static List<EraStanding> place(
            List<Seat> seats, List<Integer> awards, Map<UUID, MatchPoints> earlierMatchPoints) {
        Objects.requireNonNull(seats, "seats must not be null");
        Objects.requireNonNull(awards, "awards must not be null");
        Objects.requireNonNull(earlierMatchPoints, "earlierMatchPoints must not be null");

        var ranked = seats.stream()
                .filter(Seat::eligible)
                .sorted(Comparator.comparingInt(Seat::eraScore).reversed())
                .toList();
        var awardByPlayer = new HashMap<UUID, MatchPoints>();
        int place = 0;
        while (place < ranked.size()) {
            int eraScore = ranked.get(place).eraScore();
            int tiedUntil = place;
            while (tiedUntil < ranked.size() && ranked.get(tiedUntil).eraScore() == eraScore) {
                tiedUntil++;
            }
            var placeAwards = new ArrayList<Integer>();
            for (int occupied = place; occupied < tiedUntil; occupied++) {
                placeAwards.add(occupied < awards.size() ? awards.get(occupied) : 0);
            }
            var shared = MatchPoints.mean(placeAwards);
            for (int tied = place; tied < tiedUntil; tied++) {
                awardByPlayer.put(ranked.get(tied).playerId(), shared);
            }
            place = tiedUntil;
        }

        return seats.stream()
                .sorted(Seat.TABLE_ORDER)
                .map(seat -> {
                    var award = awardByPlayer.getOrDefault(seat.playerId(), MatchPoints.ZERO);
                    var earlier = earlierMatchPoints.getOrDefault(seat.playerId(), MatchPoints.ZERO);
                    return new EraStanding(
                            seat.playerId(),
                            seat.seatNumber(),
                            seat.eraScore(),
                            seat.eligible(),
                            award,
                            earlier.plus(award));
                })
                .toList();
    }

    /**
     * @param seatNumber the seat's position at the table, or null when unknown
     * @param eraScore the points the seat gained in the era
     */
    public record Seat(UUID playerId, Integer seatNumber, int eraScore, boolean abandoned) {

        /** Seat number first; a seat without one follows, ordered by player id. */
        public static final Comparator<Seat> TABLE_ORDER = Comparator.comparing(
                        Seat::seatNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(Seat::playerId);

        public Seat {
            Objects.requireNonNull(playerId, "playerId must not be null");
        }

        public boolean eligible() {
            return !abandoned && eraScore >= 1;
        }
    }
}
