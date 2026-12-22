package io.github.temporalrift.game.session.domain.game;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/** The mutable state of an in-progress or ended {@link Game}, reconstituted from persistence. */
public record GameProgress(
        int eraCounter,
        Set<UUID> cascadedEventIds,
        boolean collapsePending,
        List<PendingCarryOverEvent> pendingCarryOverEvents,
        Map<UUID, DrawnFutureEvent> drawnEvents,
        GameStatus status,
        int resolutionAppliedEra,
        StandingsFormat standingsFormat,
        ActionMode actionMode,
        ObjectiveMarkRules objectiveMarkRules) {

    public GameProgress(
            int eraCounter,
            Set<UUID> cascadedEventIds,
            boolean collapsePending,
            List<PendingCarryOverEvent> pendingCarryOverEvents,
            Map<UUID, DrawnFutureEvent> drawnEvents,
            GameStatus status,
            int resolutionAppliedEra,
            StandingsFormat standingsFormat) {
        this(
                eraCounter,
                cascadedEventIds,
                collapsePending,
                pendingCarryOverEvents,
                drawnEvents,
                status,
                resolutionAppliedEra,
                standingsFormat,
                ActionMode.SINGLE_SLOT,
                null);
    }

    public GameProgress(
            int eraCounter,
            Set<UUID> cascadedEventIds,
            boolean collapsePending,
            List<PendingCarryOverEvent> pendingCarryOverEvents,
            Map<UUID, DrawnFutureEvent> drawnEvents,
            GameStatus status,
            int resolutionAppliedEra) {
        this(
                eraCounter,
                cascadedEventIds,
                collapsePending,
                pendingCarryOverEvents,
                drawnEvents,
                status,
                resolutionAppliedEra,
                StandingsFormat.TOTAL);
    }

    public GameProgress(
            int eraCounter,
            Set<UUID> cascadedEventIds,
            boolean collapsePending,
            List<PendingCarryOverEvent> pendingCarryOverEvents,
            Map<UUID, DrawnFutureEvent> drawnEvents,
            GameStatus status) {
        this(eraCounter, cascadedEventIds, collapsePending, pendingCarryOverEvents, drawnEvents, status, 0);
    }

    public GameProgress {
        cascadedEventIds = Set.copyOf(Objects.requireNonNull(cascadedEventIds, "cascadedEventIds must not be null"));
        pendingCarryOverEvents =
                List.copyOf(Objects.requireNonNull(pendingCarryOverEvents, "pendingCarryOverEvents must not be null"));
        drawnEvents = Map.copyOf(Objects.requireNonNull(drawnEvents, "drawnEvents must not be null"));
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(standingsFormat, "standingsFormat must not be null");
        Objects.requireNonNull(actionMode, "actionMode must not be null");
        if (objectiveMarkRules != null && actionMode != ActionMode.TWO_SLOT) {
            throw new IllegalArgumentException("Objective marks require two-slot play");
        }
    }
}
