package io.github.temporalrift.game.scoring.application.command;

import java.time.Clock;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.EraPlacementCommand;
import io.github.temporalrift.game.scoring.domain.placement.EraPlacement;
import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.scoring.domain.placement.EraStandingsUpdated;
import io.github.temporalrift.game.scoring.domain.playerscore.InvalidScoreEraException;
import io.github.temporalrift.game.scoring.domain.playerscore.PlayerScore;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.StandingsRulesPort;

@Service
@Transactional
public class EraPlacementCommandHandler implements EraPlacementCommand {

    private final StandingsRulesPort standingsRules;
    private final EraScoreRepository eraScoreRepository;
    private final EraStandingRepository eraStandingRepository;
    private final ScoringPlayerRepository scoringPlayerRepository;
    private final ScoringEventPublisher scoringEventPublisher;
    private final Clock clock;

    public EraPlacementCommandHandler(
            StandingsRulesPort standingsRules,
            EraScoreRepository eraScoreRepository,
            EraStandingRepository eraStandingRepository,
            ScoringPlayerRepository scoringPlayerRepository,
            ScoringEventPublisher scoringEventPublisher,
            Clock clock) {
        this.standingsRules = Objects.requireNonNull(standingsRules);
        this.eraScoreRepository = Objects.requireNonNull(eraScoreRepository);
        this.eraStandingRepository = Objects.requireNonNull(eraStandingRepository);
        this.scoringPlayerRepository = Objects.requireNonNull(scoringPlayerRepository);
        this.scoringEventPublisher = Objects.requireNonNull(scoringEventPublisher);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override
    public List<PlacedSeat> place(UUID gameId, int eraNumber, Set<UUID> abandonedPlayerIds) {
        Objects.requireNonNull(gameId, "gameId must not be null");
        Objects.requireNonNull(abandonedPlayerIds, "abandonedPlayerIds must not be null");
        if (eraNumber < 1) {
            throw new InvalidScoreEraException(eraNumber);
        }
        if (standingsRules.format() != StandingsFormat.ERA_PLACEMENT) {
            return List.of();
        }

        var stored = eraStandingRepository.findEra(gameId, eraNumber);
        if (!stored.isEmpty()) {
            return placedSeats(stored);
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

        var standings = EraPlacement.place(seats, standingsRules.placementAwards(), earlierMatchPoints);
        eraStandingRepository.saveEra(gameId, eraNumber, standings);
        scoringEventPublisher.publish(DomainEventEnvelope.create(
                gameId,
                PlayerScore.AGGREGATE_TYPE,
                gameId,
                DomainEventEnvelope.SCHEMA_VERSION_V1,
                new EraStandingsUpdated(gameId, eraNumber, standings),
                clock));
        return placedSeats(standings);
    }

    private static List<PlacedSeat> placedSeats(List<EraStanding> standings) {
        return standings.stream()
                .map(standing -> new PlacedSeat(standing.playerId(), standing.eligible(), standing.matchPoints()))
                .toList();
    }
}
