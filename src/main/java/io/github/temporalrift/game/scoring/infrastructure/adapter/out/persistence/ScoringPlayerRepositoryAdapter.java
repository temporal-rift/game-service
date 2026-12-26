package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.model.Faction;

@Component
class ScoringPlayerRepositoryAdapter implements ScoringPlayerRepository {

    private static final String GAME_ID_REQUIRED = "gameId must not be null";

    private final ScoringPlayerJpaRepository jpaRepository;
    private final ScoringContextPlayerJpaRepository factions;

    ScoringPlayerRepositoryAdapter(
            ScoringPlayerJpaRepository jpaRepository, ScoringContextPlayerJpaRepository factions) {
        this.jpaRepository = jpaRepository;
        this.factions = factions;
    }

    @Override
    public void upsertPlayerFaction(UUID gameId, UUID playerId, Faction faction) {
        factions.upsert(UUID.randomUUID(), gameId, playerId, faction.name());
    }

    @Override
    public boolean isParticipant(UUID gameId, UUID playerId) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        Objects.requireNonNull(playerId, "playerId must not be null");
        return jpaRepository.existsByGameIdAndPlayerId(gameId, playerId);
    }

    @Override
    public void upsertPlayer(UUID gameId, UUID playerId, String playerName, int seatNumber) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(playerName, "playerName must not be null");
        jpaRepository.upsert(UUID.randomUUID(), gameId, playerId, playerName, seatNumber);
    }

    @Override
    public Map<UUID, Integer> seatNumbers(UUID gameId) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        var seats = new HashMap<UUID, Integer>();
        for (var player : jpaRepository.findAllByGameId(gameId)) {
            if (player.getSeatNumber() != null) {
                seats.put(player.getPlayerId(), player.getSeatNumber());
            }
        }
        return Map.copyOf(seats);
    }
}
