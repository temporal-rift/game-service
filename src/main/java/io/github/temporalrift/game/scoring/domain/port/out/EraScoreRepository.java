package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.Map;
import java.util.UUID;

/** Each seat's era score: the points its era scoring pass gained, recorded once per era. */
public interface EraScoreRepository {

    void recordAll(UUID gameId, int eraNumber, Map<UUID, Integer> eraScores);

    /** Era scores by player; empty when the era has not been scored. */
    Map<UUID, Integer> findEraScores(UUID gameId, int eraNumber);
}
