package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/**
 * Cross-module event: the session module ends a game with final scores; the scoring module's query API
 * shares its {@link PlayerScoreResult} shape. Lives in {@code game.shared} - the neutral shared kernel -
 * so referencing it never creates a Spring Modulith module cycle. See {@link EventsDrawn} for the
 * rationale.
 */
public record GameEnded(UUID gameId, String endReason, List<PlayerScoreResult> finalScores) {

    /** @param matchPoints the seat's match points under era placement; null when the game ranks by total score */
    public record PlayerScoreResult(
            UUID playerId, String faction, int score, MatchPoints matchPoints, Integer objectiveMarks) {
        public PlayerScoreResult(UUID playerId, String faction, int score, MatchPoints matchPoints) {
            this(playerId, faction, score, matchPoints, null);
        }

        public PlayerScoreResult(UUID playerId, String faction, int score) {
            this(playerId, faction, score, null);
        }
    }
}
