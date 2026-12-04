package io.github.temporalrift.game.session.domain.port.out;

import java.util.List;

import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/** The served standings rules. Read once when a game starts; the game and GameStarted keep them from then on. */
public interface StandingsRulesPort {

    StandingsFormat format();

    /** Match points per era place, best place first; a place past the list is awarded 0. */
    List<Integer> placementAwards();
}
