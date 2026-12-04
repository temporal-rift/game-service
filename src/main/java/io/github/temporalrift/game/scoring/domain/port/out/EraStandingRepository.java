package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;

/** Placed eras. An era is placed at most once; its standings never change afterwards. */
public interface EraStandingRepository {

    /** The era's standings in seat order; empty when the era has not been placed. */
    List<EraStanding> findEra(UUID gameId, int eraNumber);

    /** Every placed era's standings in seat order, by era number ascending. */
    Map<Integer, List<EraStanding>> findAll(UUID gameId);

    void saveEra(UUID gameId, int eraNumber, List<EraStanding> standings);

    /** Each seat's match points after the latest placed era; empty when no era has been placed. */
    default Map<UUID, MatchPoints> latestMatchPoints(UUID gameId) {
        var placed = findAll(gameId);
        if (placed.isEmpty()) {
            return Map.of();
        }
        var latest = placed.get(Collections.max(placed.keySet()));
        return latest.stream().collect(Collectors.toUnmodifiableMap(EraStanding::playerId, EraStanding::matchPoints));
    }
}
