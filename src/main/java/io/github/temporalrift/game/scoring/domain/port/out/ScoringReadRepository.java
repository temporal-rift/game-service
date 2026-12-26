package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.Faction;

/**
 * Read-only projection of scoring-owned persisted state for the score REST API. {@code faction} is the
 * real stored faction; visibility filtering happens in the query handler, not here.
 */
public interface ScoringReadRepository {

    List<RosterSeat> objectiveRoster(UUID gameId);

    record RosterSeat(UUID playerId, String playerName, Faction faction) {}
}
