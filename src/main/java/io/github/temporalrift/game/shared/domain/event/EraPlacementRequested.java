package io.github.temporalrift.game.shared.domain.event;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * Cross-module event: under era placement, the session module asks the scoring module to place a scored era at its
 * ending decision. Only the session knows abandonment, so it names the seats that abandoned by then. The session
 * decides the era's ending once {@link EraPlaced} answers. Lives in {@code game.shared} - the neutral shared kernel -
 * so referencing it never creates a Spring Modulith module cycle. See {@link EventsDrawn} for the rationale.
 */
public record EraPlacementRequested(UUID gameId, int eraNumber, Set<UUID> abandonedPlayerIds) {

    public EraPlacementRequested {
        Objects.requireNonNull(gameId, "gameId must not be null");
        abandonedPlayerIds =
                Set.copyOf(Objects.requireNonNull(abandonedPlayerIds, "abandonedPlayerIds must not be null"));
    }
}
