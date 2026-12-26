package io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;

import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.ScoringApi;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.EraObjectiveMarks;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.Faction;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.ObjectiveMark;
import io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest.v1.model.PlayerScore;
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
        var snapshots = result.objectiveMarkHistory().stream()
                .map(era -> new EraObjectiveMarks(
                        era.eraNumber(),
                        era.marks().stream()
                                .map(mark -> new ObjectiveMark(mark.playerId(), mark.delta(), mark.total()))
                                .toList()))
                .toList();
        return ResponseEntity.ok(new ScoresHistoryResponse(snapshots, result.gameId()));
    }

    private static PlayerScore toPlayerScore(GetScoresUseCase.PlayerScoreRow row) {
        var playerScore = new PlayerScore(row.objectiveMarks(), row.playerId(), row.playerName());
        if (row.faction() != null) {
            playerScore.faction(Faction.fromValue(row.faction().name()));
        }
        return playerScore;
    }
}
