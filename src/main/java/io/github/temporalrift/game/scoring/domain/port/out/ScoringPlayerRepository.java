package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.Map;
import java.util.UUID;

/**
 * Scoring-owned projection of player display names and seats, fed by public session events so scoring never
 * reads session module internals. Backs the {@code playerName} field of the score API.
 */
public interface ScoringPlayerRepository {

    boolean isParticipant(UUID gameId, UUID playerId);

    /** @param seatNumber the player's position in the started game's roster, from 1 */
    void upsertPlayer(UUID gameId, UUID playerId, String playerName, int seatNumber);

    /** Seat numbers by player; a player recorded before seats were kept is missing. */
    Map<UUID, Integer> seatNumbers(UUID gameId);
}
