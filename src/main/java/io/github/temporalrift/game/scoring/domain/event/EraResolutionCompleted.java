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
        terminalResolutions = List.copyOf(terminalResolutions);
        chainFactEventIds = unique(chainFactEventIds);
        actionFactEventIds = unique(actionFactEventIds);
        mimicCopyEventIds = unique(mimicCopyEventIds);
    }

    private static List<UUID> unique(List<UUID> ids) {
        if (ids.stream().distinct().count() != ids.size()) {
            throw new IllegalArgumentException("Duplicate scoring fact identity");
        }
        return List.copyOf(ids);
    }

    public EraResolutionCompleted(UUID gameId, int eraNumber, List<TerminalResolution> terminals, List<UUID> chains) {
        this(gameId, eraNumber, terminals, chains, List.of(), List.of());
    }

    public EraResolutionCompleted(UUID gameId, int eraNumber, List<TerminalResolution> terminals) {
        this(gameId, eraNumber, terminals, List.of());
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
