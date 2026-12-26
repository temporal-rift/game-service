package io.github.temporalrift.game.scoring.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.Faction;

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

    /** Factions remain private until the final reveal. */
    record PlayerScoreRow(UUID playerId, String playerName, int objectiveMarks, Faction faction) {}
}
