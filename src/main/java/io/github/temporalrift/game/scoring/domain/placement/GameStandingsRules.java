package io.github.temporalrift.game.scoring.domain.placement;

import java.util.List;
import java.util.Objects;

import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/**
 * The standings rules a game started with, as {@code GameStarted} announced them. A game keeps them for its whole
 * life, so a later configuration change reaches only games that start after it.
 *
 * @param awards match points per era place; empty unless the format is era placement
 */
public record GameStandingsRules(StandingsFormat format, List<Integer> awards) {

    /** The rules of a game that recorded none: ranked by total score. */
    public static final GameStandingsRules TOTAL = new GameStandingsRules(StandingsFormat.TOTAL, List.of());

    public GameStandingsRules {
        Objects.requireNonNull(format, "format must not be null");
        awards = format == StandingsFormat.ERA_PLACEMENT
                ? List.copyOf(Objects.requireNonNull(awards, "awards must not be null under era placement"))
                : List.of();
    }

    public boolean placesEras() {
        return format == StandingsFormat.ERA_PLACEMENT;
    }
}
