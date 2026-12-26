package io.github.temporalrift.game.scoring.application.query;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@Service
@Transactional(readOnly = true)
class GetScoringHistoryQueryHandler implements GetScoringHistoryUseCase {

    private final ScoringPlayerRepository scoringPlayerRepository;
    private final ObjectiveLedgerRepository ledgers;

    GetScoringHistoryQueryHandler(ScoringPlayerRepository scoringPlayerRepository, ObjectiveLedgerRepository ledgers) {
        this.scoringPlayerRepository = scoringPlayerRepository;
        this.ledgers = ledgers;
    }

    @Override
    public Result handle(Query query) {
        requireParticipant(query);
        var ledger =
                ledgers.findLedger(query.gameId()).orElseThrow(() -> new ScoringGameNotFoundException(query.gameId()));
        return new Result(query.gameId(), ledger.history());
    }

    private void requireParticipant(Query query) {
        if (!scoringPlayerRepository.isParticipant(query.gameId(), query.playerId())) {
            throw new ScoringGameNotFoundException(query.gameId());
        }
    }
}
