package io.github.temporalrift.game.scoring.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;

public interface GetScoringHistoryUseCase {

    Result handle(Query query);

    record Query(UUID gameId, UUID playerId) {

        public Query {
            Objects.requireNonNull(gameId, "gameId must not be null");
            Objects.requireNonNull(playerId, "playerId must not be null");
        }
    }

    record Result(UUID gameId, List<ObjectiveMarksBanked> objectiveMarkHistory) {
        public Result {
            objectiveMarkHistory = List.copyOf(objectiveMarkHistory);
        }
    }
}
