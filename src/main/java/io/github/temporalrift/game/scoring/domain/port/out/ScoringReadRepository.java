package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.shared.domain.model.Faction;

/**
 * Read-only projection of scoring-owned persisted state for the score REST API. {@code faction} is the
 * real stored faction; visibility filtering happens in the query handler, not here.
 */
public interface ScoringReadRepository {

    List<CurrentScoreRow> findCurrentScores(UUID gameId);

    List<CurrentScoreRow> objectiveRoster(UUID gameId);

    List<ScoreHistoryRow> findScoreHistory(UUID gameId);

    record CurrentScoreRow(UUID gameId, int eraNumber, UUID playerId, String playerName, int score, Faction faction) {}

    /** {@code suppressedBy} names the reason credited instead of this zero-point row; null for a credited row. */
    record ScoreHistoryRow(
            UUID gameId, int eraNumber, UUID playerId, int pointsDelta, ScoreReason reason, ScoreReason suppressedBy) {

        /** A credited row. */
        public ScoreHistoryRow(UUID gameId, int eraNumber, UUID playerId, int pointsDelta, ScoreReason reason) {
            this(gameId, eraNumber, playerId, pointsDelta, reason, null);
        }
    }
}
