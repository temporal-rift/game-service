package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/** Settlement facts for one era, including re-cascades of events counted in previous eras. */
public record ObjectiveEraSettled(
        UUID gameId, int eraNumber, int cascadeCount, List<UUID> seats, Set<UUID> recipients) {
    public ObjectiveEraSettled {
        seats = List.copyOf(seats);
        recipients = Set.copyOf(recipients);
        if (seats.isEmpty() || Set.copyOf(seats).size() != seats.size() || !seats.containsAll(recipients)) {
            throw new IllegalArgumentException("Invalid settlement roster");
        }
    }
}
