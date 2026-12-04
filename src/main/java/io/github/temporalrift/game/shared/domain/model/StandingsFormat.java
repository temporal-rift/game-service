package io.github.temporalrift.game.shared.domain.model;

/** How a game ranks its seats. */
public enum StandingsFormat {

    /** Seats rank by total score. */
    TOTAL,

    /** Each era places its seats by era score and awards match points; seats rank by match points. */
    ERA_PLACEMENT
}
