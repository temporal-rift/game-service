package io.github.temporalrift.game.scoring.application.query;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.PlayerScoreQuery;
import io.github.temporalrift.game.scoring.domain.playerscore.PlayerScore;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.PlayerScoreRepository;
import io.github.temporalrift.game.shared.domain.event.GameEnded;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.StandingsRulesPort;

@Service
@Transactional(readOnly = true)
public class PlayerScoreQueryService implements PlayerScoreQuery {

    private final PlayerScoreRepository playerScoreRepository;
    private final EraStandingRepository eraStandingRepository;
    private final StandingsRulesPort standingsRules;

    public PlayerScoreQueryService(
            PlayerScoreRepository playerScoreRepository,
            EraStandingRepository eraStandingRepository,
            StandingsRulesPort standingsRules) {
        this.playerScoreRepository = playerScoreRepository;
        this.eraStandingRepository = eraStandingRepository;
        this.standingsRules = standingsRules;
    }

    /** Under era placement each result carries the seat's match points over every placed era. */
    @Override
    public List<GameEnded.PlayerScoreResult> getScores(UUID gameId) {
        Objects.requireNonNull(gameId, "gameId must not be null");
        var matchPoints = matchPoints(gameId);
        return playerScoreRepository.findAllByGameId(gameId).stream()
                .sorted(Comparator.comparing(PlayerScore::playerId))
                .map(score -> new GameEnded.PlayerScoreResult(
                        score.playerId(),
                        score.faction().name(),
                        score.totalScore(),
                        matchPoints == null ? null : matchPoints.getOrDefault(score.playerId(), MatchPoints.ZERO)))
                .toList();
    }

    /** Match points after the latest placed era; null when the game ranks by total score. */
    private Map<UUID, MatchPoints> matchPoints(UUID gameId) {
        if (standingsRules.format() != StandingsFormat.ERA_PLACEMENT) {
            return null;
        }
        return eraStandingRepository.latestMatchPoints(gameId);
    }
}
