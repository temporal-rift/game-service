package io.github.temporalrift.game.scoring.domain.placement;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** An era was placed: every seat's standing in seat order. */
public record EraStandingsUpdated(UUID gameId, int eraNumber, List<EraStanding> standings) {

    public EraStandingsUpdated {
        Objects.requireNonNull(gameId, "gameId must not be null");
        standings = List.copyOf(standings);
    }
}
