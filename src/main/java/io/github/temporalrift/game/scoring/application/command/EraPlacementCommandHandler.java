package io.github.temporalrift.game.scoring.application.command;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.domain.placement.EraPlacement;
import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.scoring.domain.playerscore.InvalidScoreEraException;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.GameStandingsRulesRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.event.EraPlaced;
import io.github.temporalrift.game.shared.domain.event.EraPlacementRequested;

/**
 * Places a scored era when the session asks, at the era's ending decision, and answers with {@link EraPlaced}. The era
 * A repeated request answers from the stored standings.
 */
@Service
@Transactional
public class EraPlacementCommandHandler {

    private final GameStandingsRulesRepository standingsRules;
    private final EraScoreRepository eraScoreRepository;
    private final EraStandingRepository eraStandingRepository;
    private final ScoringPlayerRepository scoringPlayerRepository;
    private final ApplicationEventPublisher applicationEventPublisher;

    public EraPlacementCommandHandler(
            GameStandingsRulesRepository standingsRules,
            EraScoreRepository eraScoreRepository,
            EraStandingRepository eraStandingRepository,
            ScoringPlayerRepository scoringPlayerRepository,
            ApplicationEventPublisher applicationEventPublisher) {
        this.standingsRules = Objects.requireNonNull(standingsRules);
        this.eraScoreRepository = Objects.requireNonNull(eraScoreRepository);
        this.eraStandingRepository = Objects.requireNonNull(eraStandingRepository);
        this.scoringPlayerRepository = Objects.requireNonNull(scoringPlayerRepository);
        this.applicationEventPublisher = Objects.requireNonNull(applicationEventPublisher);
    }

    public void place(EraPlacementRequested request) {
        Objects.requireNonNull(request, "request must not be null");
        var gameId = request.gameId();
        var eraNumber = request.eraNumber();
        var abandonedPlayerIds = request.abandonedPlayerIds();
        if (eraNumber < 1) {
            throw new InvalidScoreEraException(eraNumber);
        }
        var rules = standingsRules.find(gameId);
        // The session asks only for a game it started under era placement. Until this module has recorded that game's
        // rules, failing keeps the request incomplete, so it is resubmitted instead of answered with wrong standings.
        if (!rules.placesEras()) {
            throw new IllegalStateException("Game " + gameId + " has no era placement rules recorded");
        }

        var stored = eraStandingRepository.findEra(gameId, eraNumber);
        if (!stored.isEmpty()) {
            answer(gameId, eraNumber, stored);
            return;
        }

        var eraScores = eraScoreRepository.findEraScores(gameId, eraNumber);
        var seatNumbers = scoringPlayerRepository.seatNumbers(gameId);
        var playerIds = new LinkedHashSet<UUID>(seatNumbers.keySet());
        playerIds.addAll(eraScores.keySet());
        var seats = playerIds.stream()
                .map(playerId -> new EraPlacement.Seat(
                        playerId,
                        seatNumbers.get(playerId),
                        eraScores.getOrDefault(playerId, 0),
                        abandonedPlayerIds.contains(playerId)))
                .toList();

        var earlierMatchPoints = eraStandingRepository.findAll(gameId).entrySet().stream()
                .filter(era -> era.getKey() < eraNumber)
                .reduce((earlier, later) -> later)
                .map(latest -> latest.getValue().stream()
                        .collect(Collectors.toMap(EraStanding::playerId, EraStanding::matchPoints)))
                .orElseGet(Map::of);

        var standings = EraPlacement.place(seats, rules.awards(), earlierMatchPoints);
        eraStandingRepository.saveEra(gameId, eraNumber, standings);
        answer(gameId, eraNumber, standings);
    }

    private void answer(UUID gameId, int eraNumber, List<EraStanding> standings) {
        var seats = standings.stream()
                .map(standing ->
                        new EraPlaced.PlacedSeat(standing.playerId(), standing.eligible(), standing.matchPoints()))
                .toList();
        applicationEventPublisher.publishEvent(new EraPlaced(gameId, eraNumber, seats));
    }
}
