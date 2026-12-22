package io.github.temporalrift.game.scoring.application.query;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.GameStandingsRulesRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringGameVisibilityRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository.ScoreHistoryRow;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@Service
@Transactional(readOnly = true)
class GetScoringHistoryQueryHandler implements GetScoringHistoryUseCase {

    private final ScoringReadRepository scoringReadRepository;
    private final ScoringPlayerRepository scoringPlayerRepository;
    private final ScoringGameVisibilityRepository visibilityRepository;
    private final EraStandingRepository eraStandingRepository;
    private final GameStandingsRulesRepository standingsRules;
    private final ObjectiveLedgerRepository ledgers;

    GetScoringHistoryQueryHandler(
            ScoringReadRepository scoringReadRepository,
            ScoringPlayerRepository scoringPlayerRepository,
            ScoringGameVisibilityRepository visibilityRepository,
            EraStandingRepository eraStandingRepository,
            ObjectiveLedgerRepository ledgers,
            GameStandingsRulesRepository standingsRules) {
        this.ledgers = ledgers;
        this.eraStandingRepository = eraStandingRepository;
        this.standingsRules = standingsRules;
        this.scoringReadRepository = scoringReadRepository;
        this.scoringPlayerRepository = scoringPlayerRepository;
        this.visibilityRepository = visibilityRepository;
    }

    @Override
    public Result handle(Query query) {
        requireParticipant(query);
        var objective = ledgers.findLedger(query.gameId());
        if (objective.isPresent()) {
            return new Result(query.gameId(), List.of(), objective.orElseThrow().history());
        }
        var rows = scoringReadRepository.findScoreHistory(query.gameId());
        var placedEras =
                standingsRules.find(query.gameId()).placesEras() ? eraStandingRepository.findAll(query.gameId()) : null;
        if (rows.isEmpty() && (placedEras == null || placedEras.isEmpty())) {
            throw new ScoringGameNotFoundException(query.gameId());
        }

        var factionsRevealed = visibilityRepository.areFactionsRevealed(query.gameId());
        // Rows arrive sorted by era, then playerId, then reason; a TreeMap keeps the eras ascending and each
        // era's delta list keeps the within-era ordering.
        //
        // Visibility boundary: before the final faction reveal, reason-level magnitudes are
        // faction-identifying (the public scoring table is asymmetric, e.g. +3 Annihilate implies
        // Erasers, +10 chain completion implies Weavers), so each opponent's rows within an era are
        // combined into a single per-player net entry with no reason. Totals and per-era net changes
        // stay public as intended clues for win-condition tracking; only the reason-level breakdown
        // is withheld until reveal. The caller's own rows always keep reason-level detail, and after
        // the reveal every row is returned unchanged for full auditability.
        //
        // A suppressed delta's suppressedBy follows its reason: shown whenever the reason is, withheld with it.
        var deltasByEra = new TreeMap<Integer, List<ScoreDeltaRow>>();
        // Pre-reveal opponent aggregation slots: era -> (playerId -> index in that era's delta list).
        var opponentSlotByEra = new LinkedHashMap<Integer, LinkedHashMap<UUID, Integer>>();
        for (var row : rows) {
            var deltas = deltasByEra.computeIfAbsent(row.eraNumber(), era -> new ArrayList<>());
            if (factionsRevealed || row.playerId().equals(query.playerId())) {
                deltas.add(new ScoreDeltaRow(
                        row.playerId(),
                        row.pointsDelta(),
                        row.reason().name(),
                        row.suppressedBy() == null ? null : row.suppressedBy().name()));
            } else {
                addToOpponentNet(
                        deltas, opponentSlotByEra.computeIfAbsent(row.eraNumber(), era -> new LinkedHashMap<>()), row);
            }
        }

        // Standings are public to every participant; an era placed with no score change still has its entry.
        if (placedEras != null) {
            placedEras.keySet().forEach(era -> deltasByEra.computeIfAbsent(era, ignored -> new ArrayList<>()));
        }
        var history = deltasByEra.entrySet().stream()
                .map(entry -> new EraScoreHistory(
                        entry.getKey(),
                        entry.getValue(),
                        // Absent under the total format and for an era not yet placed.
                        Optional.ofNullable(placedEras)
                                .map(placed -> placed.get(entry.getKey()))
                                .map(GetScoringHistoryQueryHandler::standingRows)
                                .orElse(null)))
                .toList();

        return new Result(query.gameId(), history);
    }

    /** Folds an opponent's row into that opponent's single reasonless net entry for the era. */
    private static void addToOpponentNet(List<ScoreDeltaRow> deltas, Map<UUID, Integer> slots, ScoreHistoryRow row) {
        var slot = slots.get(row.playerId());
        if (slot == null) {
            slots.put(row.playerId(), deltas.size());
            deltas.add(new ScoreDeltaRow(row.playerId(), row.pointsDelta(), null, null));
            return;
        }
        var existing = deltas.get(slot);
        deltas.set(
                slot, new ScoreDeltaRow(existing.playerId(), existing.pointsDelta() + row.pointsDelta(), null, null));
    }

    private static List<EraStandingRow> standingRows(List<EraStanding> standings) {
        return standings.stream()
                .map(standing -> new EraStandingRow(
                        standing.playerId(), standing.eraScore(), standing.eraAward(), standing.matchPoints()))
                .toList();
    }

    private void requireParticipant(Query query) {
        if (!scoringPlayerRepository.isParticipant(query.gameId(), query.playerId())) {
            throw new ScoringGameNotFoundException(query.gameId());
        }
    }
}
