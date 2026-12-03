package io.github.temporalrift.game.shared.domain.port.out;

import java.util.List;

import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/** How the game ranks its seats; read by the session to decide winners and by scoring to place each era. */
public interface StandingsRulesPort {

    StandingsFormat format();

    /** Match points per era place, best place first; a place past the list is awarded 0. */
    List<Integer> placementAwards();
}
