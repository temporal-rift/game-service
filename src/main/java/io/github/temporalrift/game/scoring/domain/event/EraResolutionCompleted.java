package io.github.temporalrift.game.scoring.domain.event;

import java.util.List;
import java.util.UUID;

/** Durable terminal-resolution barrier received from the timeline service. */
public record EraResolutionCompleted(
        UUID gameId,
        int eraNumber,
        List<TerminalResolution> terminalResolutions,
        List<UUID> chainFactEventIds,
        List<UUID> actionFactEventIds,
        List<UUID> mimicCopyEventIds) {
    public EraResolutionCompleted {
        // A missing list is legacy input. Only an explicit empty list attests to no results.
        chainFactEventIds = chainFactEventIds == null ? null : unique(chainFactEventIds);
        actionFactEventIds = actionFactEventIds == null ? null : unique(actionFactEventIds);
        mimicCopyEventIds = mimicCopyEventIds == null ? null : unique(mimicCopyEventIds);
    }

    private static List<UUID> unique(List<UUID> ids) {
        if (ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException("Duplicate scoring fact identity");
        }
        return List.copyOf(ids);
    }

    public EraResolutionCompleted(UUID gameId, int eraNumber, List<TerminalResolution> terminals, List<UUID> chains) {
        this(gameId, eraNumber, terminals, chains, null, null);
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
