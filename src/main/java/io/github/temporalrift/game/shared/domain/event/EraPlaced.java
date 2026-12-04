package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/**
 * Cross-module event: the scoring module answers an {@link EraPlacementRequested} with the era's standings. An era is
 * placed once; a repeated request is answered again from the stored standings. Lives in {@code game.shared} - the
 * neutral shared kernel - so referencing it never creates a Spring Modulith module cycle. See {@link EventsDrawn} for
 * the rationale.
 *
 * @param seats every starting seat in seat order, with its match points after this era
 */
public record EraPlaced(UUID gameId, int eraNumber, List<PlacedSeat> seats) {

    public EraPlaced {
        Objects.requireNonNull(gameId, "gameId must not be null");
        seats = List.copyOf(Objects.requireNonNull(seats, "seats must not be null"));
    }

    public Map<UUID, MatchPoints> matchPoints() {
        return seats.stream().collect(Collectors.toUnmodifiableMap(PlacedSeat::playerId, PlacedSeat::matchPoints));
    }

    public record PlacedSeat(UUID playerId, boolean eligible, MatchPoints matchPoints) {

        public PlacedSeat {
            Objects.requireNonNull(playerId, "playerId must not be null");
            Objects.requireNonNull(matchPoints, "matchPoints must not be null");
        }
    }
}
