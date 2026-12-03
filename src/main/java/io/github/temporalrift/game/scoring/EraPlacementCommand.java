package io.github.temporalrift.game.scoring;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/**
 * Places a scored era under era placement. The session calls it at the era's ending decision, in its own
 * transaction, before it registers any ending fact.
 */
public interface EraPlacementCommand {

    /**
     * Places the era once and publishes its standings; a repeated call returns the stored standings and publishes
     * nothing.
     *
     * @param abandonedPlayerIds the seats that have abandoned by the ending decision
     * @return every seat's match points after this era, in seat order; empty when the game ranks by total score
     */
    List<PlacedSeat> place(UUID gameId, int eraNumber, Set<UUID> abandonedPlayerIds);

    record PlacedSeat(UUID playerId, boolean eligible, MatchPoints matchPoints) {}
}
