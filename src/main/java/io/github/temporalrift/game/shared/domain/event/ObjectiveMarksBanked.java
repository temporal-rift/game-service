package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.UUID;

public record ObjectiveMarksBanked(UUID gameId, int eraNumber, List<Mark> marks) {
    public ObjectiveMarksBanked {
        marks = List.copyOf(marks);
    }

    public record Mark(UUID playerId, int delta, int total) {}
}
