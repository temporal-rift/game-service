package io.github.temporalrift.game.scoring.domain.event;

import java.util.List;
import java.util.UUID;

/** Durable terminal-resolution barrier received from the timeline service. */
public record EraResolutionCompleted(
        UUID gameId, int eraNumber, List<TerminalResolution> terminalResolutions, List<UUID> chainFactEventIds) {
    public EraResolutionCompleted {
        if (chainFactEventIds != null) {
            chainFactEventIds = List.copyOf(chainFactEventIds);
            if (chainFactEventIds.stream().distinct().count() != chainFactEventIds.size()) {
                throw new IllegalArgumentException("Duplicate chain fact identity");
            }
        }
    }

    public EraResolutionCompleted(UUID gameId, int eraNumber, List<TerminalResolution> terminals) {
        this(gameId, eraNumber, terminals, null);
    }

    public record TerminalResolution(
            UUID eventId, int revealIndex, TerminalState terminalState, UUID winningOutcomeId) {
        public boolean matches(OutcomeApplied outcome) {
            return eventId.equals(outcome.eventId())
                    && (winningOutcomeId == null || winningOutcomeId.equals(outcome.winningOutcomeId()));
        }
    }

    public enum TerminalState {
        OUTCOME_APPLIED,
        CASCADED,
        STALLED
    }
}
