package io.github.temporalrift.game.scoring.application.port.in;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;

public interface GetScoringHistoryUseCase {

    Result handle(Query query);

    record Query(UUID gameId, UUID playerId) {

        public Query {
            Objects.requireNonNull(gameId, "gameId must not be null");
            Objects.requireNonNull(playerId, "playerId must not be null");
        }
    }

    record Result(UUID gameId, List<EraScoreHistory> history, List<ObjectiveMarksBanked> objectiveMarkHistory) {
        public Result {
            history = List.copyOf(history);
            objectiveMarkHistory = objectiveMarkHistory == null ? null : List.copyOf(objectiveMarkHistory);
        }

        public Result(UUID gameId, List<EraScoreHistory> history) {
            this(gameId, history, null);
        }
    }

    /** {@code standings} is in seat order; null when the game ranks by total score or the era is not placed yet. */
    record EraScoreHistory(int eraNumber, List<ScoreDeltaRow> deltas, List<EraStandingRow> standings) {

        public EraScoreHistory {
            deltas = List.copyOf(deltas);
            standings = standings == null ? null : List.copyOf(standings);
        }

        /** An era of a game that ranks by total score. */
        public EraScoreHistory(int eraNumber, List<ScoreDeltaRow> deltas) {
            this(eraNumber, deltas, null);
        }
    }

    /** {@code suppressedBy} is set only on a suppressed delta whose {@code reason} the caller may see. */
    record ScoreDeltaRow(UUID playerId, int pointsDelta, String reason, String suppressedBy) {

        /** A credited delta. */
        public ScoreDeltaRow(UUID playerId, int pointsDelta, String reason) {
            this(playerId, pointsDelta, reason, null);
        }
    }

    record EraStandingRow(UUID playerId, int eraScore, MatchPoints eraAward, MatchPoints matchPoints) {}
}
