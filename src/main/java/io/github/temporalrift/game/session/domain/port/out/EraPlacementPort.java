package io.github.temporalrift.game.session.domain.port.out;

import java.util.Map;
import java.util.Set;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/** Places a scored era at its ending decision, before any ending fact is registered. */
public interface EraPlacementPort {

    /**
     * @param abandonedPlayerIds the seats that have abandoned by the ending decision
     * @return every seat's match points after the era; empty when the game ranks by total score
     */
    Map<UUID, MatchPoints> place(UUID gameId, int eraNumber, Set<UUID> abandonedPlayerIds);
}
