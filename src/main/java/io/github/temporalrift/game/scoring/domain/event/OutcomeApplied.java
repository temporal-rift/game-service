package io.github.temporalrift.game.scoring.domain.event;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One event's terminal outcome as published by timeline.
 *
 * @param consequentialErasures erased outcomes that changed the winner, empty if none did
 */
public record OutcomeApplied(
        UUID gameId,
        int eraNumber,
        UUID eventId,
        UUID winningOutcomeId,
        List<ProbabilityState> finalProbabilities,
        List<UUID> consequentialErasures) {

    public OutcomeApplied {
        consequentialErasures = List.copyOf(consequentialErasures);
    }

    public boolean creditsErasureOf(UUID erasedOutcomeId) {
        Objects.requireNonNull(erasedOutcomeId, "erasedOutcomeId must not be null");
        return consequentialErasures.contains(erasedOutcomeId);
    }

    public record ProbabilityState(UUID outcomeId, int probability) {}
}
