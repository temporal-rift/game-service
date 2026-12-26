package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.shared.domain.model.Faction;

@Component
class ScoringReadRepositoryAdapter implements ScoringReadRepository {

    private final ScoringPlayerJpaRepository playerJpaRepository;
    private final ScoringContextPlayerJpaRepository factions;

    ScoringReadRepositoryAdapter(
            ScoringPlayerJpaRepository playerJpaRepository, ScoringContextPlayerJpaRepository factions) {
        this.factions = factions;
        this.playerJpaRepository = playerJpaRepository;
    }

    @Override
    public List<RosterSeat> objectiveRoster(UUID gameId) {
        var assigned = factions.findAllByGameId(gameId).stream()
                .collect(Collectors.toMap(
                        ScoringContextPlayerJpaEntity::getPlayerId, row -> Faction.valueOf(row.getFaction())));
        return playerJpaRepository.findAllByGameId(gameId).stream()
                .sorted(Comparator.comparing(ScoringPlayerJpaEntity::getSeatNumber))
                .map(row -> new RosterSeat(row.getPlayerId(), row.getPlayerName(), assigned.get(row.getPlayerId())))
                .toList();
    }
}
