package io.github.temporalrift.game.session.domain.event;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ObjectiveState;

/** The ordered terminal resolutions emitted after a timeline era is fully resolved. */
public record EraResolutionCompleted(
        UUID gameId,
        int eraNumber,
        List<TerminalResolution> terminalResolutions,
        List<Evaluation> objectiveEvaluations) {

    public record Evaluation(UUID playerId, UUID eventId, UUID targetOutcomeId, boolean qualified, String reason) {}

    /** Timeline alone knows which commitments survived. An explicit empty list attests to none. */
    public Set<UUID> eligiblePlayers(ObjectiveState state, List<UUID> seats) {
        if (state.era() != eraNumber
                || !state.ready()
                || objectiveEvaluations == null
                || terminalResolutions == null
                || terminalResolutions.isEmpty()
                || terminalResolutions.size() != state.draw().size()) {
            throw invalidSettlement();
        }
        var applied = appliedEvents(state);
        return recipients(seats, state, applied);
    }

    private Set<UUID> appliedEvents(ObjectiveState state) {
        var applied = new HashSet<UUID>();
        for (int i = 0; i < state.draw().size(); i++) {
            var terminal = terminalResolutions.get(i);
            var draw = state.draw().get(i);
            if (terminal == null
                    || terminal.revealIndex() != i
                    || !draw.eventId().equals(terminal.eventId())
                    || terminal.terminalState() == null) {
                throw invalidSettlement();
            }
            if (terminal.terminalState() == TerminalState.OUTCOME_APPLIED) {
                if (terminal.winningOutcomeId() == null || !draw.outcomes().contains(terminal.winningOutcomeId())) {
                    throw invalidSettlement();
                }
                applied.add(draw.eventId());
            } else if (terminal.winningOutcomeId() != null) {
                throw invalidSettlement();
            }
        }
        return applied;
    }

    private Set<UUID> recipients(List<UUID> seats, ObjectiveState state, Set<UUID> applied) {
        var actors = new HashSet<UUID>();
        var eligible = new HashSet<UUID>();
        for (var evaluation : objectiveEvaluations) {
            if (evaluation == null
                    || evaluation.playerId() == null
                    || !seats.contains(evaluation.playerId())
                    || !actors.add(evaluation.playerId())
                    || !validEvaluation(evaluation, state)) {
                throw invalidSettlement();
            }
            if (evaluation.qualified() && applied.contains(evaluation.eventId())) {
                eligible.add(evaluation.playerId());
            }
        }
        return Set.copyOf(eligible);
    }

    private static boolean validEvaluation(Evaluation evaluation, ObjectiveState state) {
        return evaluation.reason() != null
                && !"UNKNOWN".equals(evaluation.reason())
                && evaluation.qualified() == "QUALIFIED".equals(evaluation.reason())
                && state.draw().stream()
                        .anyMatch(draw -> draw.eventId().equals(evaluation.eventId())
                                && (evaluation.targetOutcomeId() == null
                                        || draw.outcomes().contains(evaluation.targetOutcomeId())));
    }

    private static IllegalArgumentException invalidSettlement() {
        return new IllegalArgumentException("Invalid objective settlement");
    }

    public record TerminalResolution(
            UUID eventId, int revealIndex, TerminalState terminalState, UUID winningOutcomeId) {}

    public enum TerminalState {
        OUTCOME_APPLIED,
        CASCADED,
        STALLED
    }
}
