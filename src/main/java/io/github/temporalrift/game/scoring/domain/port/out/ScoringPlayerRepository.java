package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.Map;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.Faction;

/** Scoring projection of seats, names and independently assigned factions. */
public interface ScoringPlayerRepository {

    boolean isParticipant(UUID gameId, UUID playerId);

    void upsertPlayerFaction(UUID gameId, UUID playerId, Faction faction);

    /** @param seatNumber the player's position in the started game's roster, from 1 */
    void upsertPlayer(UUID gameId, UUID playerId, String playerName, int seatNumber);

    /** Seat numbers by player; a player recorded before seats were kept is missing. */
    Map<UUID, Integer> seatNumbers(UUID gameId);
}
