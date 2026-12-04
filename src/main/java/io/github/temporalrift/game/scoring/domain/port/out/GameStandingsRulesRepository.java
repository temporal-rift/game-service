package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.UUID;

import io.github.temporalrift.game.scoring.domain.placement.GameStandingsRules;

/** Each game's standings rules, recorded once when the game starts. */
public interface GameStandingsRulesRepository {

    /** Records the game's rules; the first record wins, so a redelivered start changes nothing. */
    void recordIfAbsent(UUID gameId, GameStandingsRules rules);

    /** The game's rules; {@link GameStandingsRules#TOTAL} when the game recorded none. */
    GameStandingsRules find(UUID gameId);
}
