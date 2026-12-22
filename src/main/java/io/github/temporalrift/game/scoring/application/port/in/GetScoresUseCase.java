package io.github.temporalrift.game.scoring.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;

public interface GetScoresUseCase {

    Result handle(Query query);

    record Query(UUID gameId, UUID playerId) {

        public Query {
            Objects.requireNonNull(gameId, "gameId must not be null");
            Objects.requireNonNull(playerId, "playerId must not be null");
        }
    }

    record Result(UUID gameId, int eraNumber, List<PlayerScoreRow> scores) {

        public Result(UUID gameId, int eraNumber, List<PlayerScoreRow> scores) {
            this.gameId = gameId;
            this.eraNumber = eraNumber;
            this.scores = List.copyOf(scores);
        }
    }

    /**
     * A player's current total score. {@code faction} is null while factions are hidden; {@code matchPoints} is null
     * when the game ranks by total score.
     */
    record PlayerScoreRow(
            UUID playerId,
            String playerName,
            int score,
            Faction faction,
            MatchPoints matchPoints,
            Integer objectiveMarks) {
        public PlayerScoreRow(UUID playerId, String playerName, int score, Faction faction, MatchPoints matchPoints) {
            this(playerId, playerName, score, faction, matchPoints, null);
        }

        /** A row of a game that ranks by total score. */
        public PlayerScoreRow(UUID playerId, String playerName, int score, Faction faction) {
            this(playerId, playerName, score, faction, null);
        }
    }
}
