package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.UUID;

/**
 * Cross-module event: the session module's era-advancement saga requests that the action module opens a
 * new action round. Lives in {@code game.shared} - the neutral shared kernel - so referencing it never
 * creates a Spring Modulith module cycle. See {@link EventsDrawn} for the rationale.
 *
 * <p>All participants determine the timer. Only active players receive availability and submit plans.
 */
public record StartActionRoundRequested(
        UUID gameId, int eraNumber, int roundNumber, List<UUID> playerIds, List<UUID> activePlayerIds) {
    public StartActionRoundRequested {
        playerIds = List.copyOf(playerIds);
        activePlayerIds = List.copyOf(activePlayerIds);
    }
}
