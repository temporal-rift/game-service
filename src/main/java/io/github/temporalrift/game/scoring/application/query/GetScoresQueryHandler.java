package io.github.temporalrift.game.scoring.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringGameVisibilityRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository.CurrentScoreRow;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.StandingsRulesPort;

@Service
@Transactional(readOnly = true)
class GetScoresQueryHandler implements GetScoresUseCase {

    private final ScoringReadRepository scoringReadRepository;
    private final ScoringPlayerRepository scoringPlayerRepository;
    private final ScoringGameVisibilityRepository visibilityRepository;
    private final EraStandingRepository eraStandingRepository;
    private final StandingsRulesPort standingsRules;

    GetScoresQueryHandler(
            ScoringReadRepository scoringReadRepository,
            ScoringPlayerRepository scoringPlayerRepository,
            ScoringGameVisibilityRepository visibilityRepository,
            EraStandingRepository eraStandingRepository,
            StandingsRulesPort standingsRules) {
        this.eraStandingRepository = eraStandingRepository;
        this.standingsRules = standingsRules;
        this.scoringReadRepository = scoringReadRepository;
        this.scoringPlayerRepository = scoringPlayerRepository;
        this.visibilityRepository = visibilityRepository;
    }

    @Override
    public Result handle(Query query) {
        requireParticipant(query);
        var rows = scoringReadRepository.findCurrentScores(query.gameId());
        if (rows.isEmpty()) {
            throw new ScoringGameNotFoundException(query.gameId());
        }

        var factionsRevealed = visibilityRepository.areFactionsRevealed(query.gameId());
        var eraNumber = rows.stream().mapToInt(CurrentScoreRow::eraNumber).max().orElse(0);

        // Match points are public to every participant under era placement and absent otherwise.
        var matchPoints = standingsRules.format() == StandingsFormat.ERA_PLACEMENT
                ? eraStandingRepository.latestMatchPoints(query.gameId())
                : null;
        var scores = rows.stream()
                .map(row -> new PlayerScoreRow(
                        row.playerId(),
                        row.playerName(),
                        row.score(),
                        visibleFaction(row.faction(), factionsRevealed),
                        matchPoints == null ? null : matchPoints.getOrDefault(row.playerId(), MatchPoints.ZERO)))
                .toList();

        return new Result(query.gameId(), eraNumber, scores);
    }

    private void requireParticipant(Query query) {
        if (!scoringPlayerRepository.isParticipant(query.gameId(), query.playerId())) {
            throw new ScoringGameNotFoundException(query.gameId());
        }
    }

    private static Faction visibleFaction(Faction faction, boolean factionsRevealed) {
        return factionsRevealed ? faction : null;
    }
}
