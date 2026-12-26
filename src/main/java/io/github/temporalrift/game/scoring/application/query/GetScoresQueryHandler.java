package io.github.temporalrift.game.scoring.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringGameVisibilityRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@Service
@Transactional(readOnly = true)
class GetScoresQueryHandler implements GetScoresUseCase {

    private final ScoringReadRepository scoringReadRepository;
    private final ScoringPlayerRepository scoringPlayerRepository;
    private final ScoringGameVisibilityRepository visibilityRepository;
    private final ObjectiveLedgerRepository ledgers;

    GetScoresQueryHandler(
            ScoringReadRepository scoringReadRepository,
            ScoringPlayerRepository scoringPlayerRepository,
            ScoringGameVisibilityRepository visibilityRepository,
            ObjectiveLedgerRepository ledgers) {
        this.ledgers = ledgers;
        this.scoringReadRepository = scoringReadRepository;
        this.scoringPlayerRepository = scoringPlayerRepository;
        this.visibilityRepository = visibilityRepository;
    }

    @Override
    public Result handle(Query query) {
        requireParticipant(query);
        var ledger =
                ledgers.findLedger(query.gameId()).orElseThrow(() -> new ScoringGameNotFoundException(query.gameId()));
        var roster = scoringReadRepository.objectiveRoster(query.gameId());
        if (roster.isEmpty()) {
            throw new ScoringGameNotFoundException(query.gameId());
        }
        boolean revealed = visibilityRepository.areFactionsRevealed(query.gameId());
        var seats = roster.stream()
                .map(row -> new PlayerScoreRow(
                        row.playerId(),
                        row.playerName(),
                        ledger.total(row.playerId()),
                        visibleFaction(row.faction(), revealed)))
                .toList();
        return new Result(query.gameId(), ledger.history().size(), seats);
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
