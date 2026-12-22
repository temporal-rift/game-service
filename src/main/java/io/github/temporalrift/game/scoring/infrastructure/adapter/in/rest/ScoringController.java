package io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.ScoringApi;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.EraHistory;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.EraObjectiveMarks;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.EraStanding;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.Faction;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.MatchPoints;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.ObjectiveMark;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.PlayerScore;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.ScoreDelta;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.ScoresHistoryResponse;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.ScoresResponse;
import io.github.temporalrift.game.shared.infrastructure.config.CurrentPlayer;

@RestController
class ScoringController implements ScoringApi {

    private final GetScoresUseCase getScoresUseCase;
    private final GetScoringHistoryUseCase getScoringHistoryUseCase;

    ScoringController(GetScoresUseCase getScoresUseCase, GetScoringHistoryUseCase getScoringHistoryUseCase) {
        this.getScoresUseCase = getScoresUseCase;
        this.getScoringHistoryUseCase = getScoringHistoryUseCase;
    }

    @Override
    public ResponseEntity<ScoresResponse> getScores(UUID gameId) {
        var result = getScoresUseCase.handle(new GetScoresUseCase.Query(gameId, CurrentPlayer.id()));
        var scores =
                result.scores().stream().map(ScoringController::toPlayerScore).toList();
        return ResponseEntity.ok(new ScoresResponse(result.gameId(), result.eraNumber(), scores));
    }

    @Override
    public ResponseEntity<ScoresHistoryResponse> getScoresHistory(UUID gameId) {
        var result = getScoringHistoryUseCase.handle(new GetScoringHistoryUseCase.Query(gameId, CurrentPlayer.id()));
        var history =
                result.history().stream().map(ScoringController::toEraHistory).toList();
        var snapshots = result.objectiveMarkHistory() == null
                ? null
                : result.objectiveMarkHistory().stream()
                        .map(era -> new EraObjectiveMarks(
                                era.eraNumber(),
                                era.marks().stream()
                                        .map(mark -> new ObjectiveMark(mark.playerId(), mark.delta(), mark.total()))
                                        .toList()))
                        .toList();
        return ResponseEntity.ok(new ScoresHistoryResponse(result.gameId(), history).objectiveMarkHistory(snapshots));
    }

    private static PlayerScore toPlayerScore(GetScoresUseCase.PlayerScoreRow row) {
        var playerScore = new PlayerScore(row.playerId(), row.playerName(), row.score());
        if (row.faction() != null) {
            playerScore.faction(Faction.fromValue(row.faction().name()));
        }
        if (row.matchPoints() != null) {
            playerScore.matchPoints(toMatchPoints(row.matchPoints()));
        }
        return playerScore.objectiveMarks(row.objectiveMarks());
    }

    private static EraHistory toEraHistory(GetScoringHistoryUseCase.EraScoreHistory era) {
        var eraHistory = new EraHistory(
                era.eraNumber(),
                era.deltas().stream().map(ScoringController::toScoreDelta).toList());
        // The generated model starts with an empty list; null keeps the field absent under TOTAL.
        eraHistory.standings(null);
        if (era.standings() != null) {
            eraHistory.standings(era.standings().stream()
                    .map(standing -> new EraStanding(
                            standing.playerId(),
                            standing.eraScore(),
                            toMatchPoints(standing.eraAward()),
                            toMatchPoints(standing.matchPoints())))
                    .toList());
        }
        return eraHistory;
    }

    private static ScoreDelta toScoreDelta(GetScoringHistoryUseCase.ScoreDeltaRow row) {
        var scoreDelta = new ScoreDelta(row.playerId(), row.pointsDelta());
        if (row.reason() != null) {
            scoreDelta.reason(row.reason());
        }
        if (row.suppressedBy() != null) {
            scoreDelta.suppressedBy(row.suppressedBy());
        }
        return scoreDelta;
    }

    private static MatchPoints toMatchPoints(io.github.temporalrift.game.shared.domain.model.MatchPoints matchPoints) {
        return new MatchPoints(matchPoints.numerator(), matchPoints.denominator());
    }
}
