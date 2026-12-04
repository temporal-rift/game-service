package io.github.temporalrift.game.scoring.application.listener;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.placement.GameStandingsRules;
import io.github.temporalrift.game.scoring.domain.port.out.GameStandingsRulesRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.event.GameStarted;

/**
 * Projects public session events into the scoring-owned read model backing the score REST API:
 * player display names from the game's starting roster, and the standings rules the game keeps for its whole life.
 * Both writes are idempotent, so Modulith's at-least-once listener retry needs no extra dedup.
 */
@Component
class ScoringReadProjectionEventListener {

    private final ScoringPlayerRepository playerRepository;
    private final GameStandingsRulesRepository standingsRulesRepository;

    ScoringReadProjectionEventListener(
            ScoringPlayerRepository playerRepository, GameStandingsRulesRepository standingsRulesRepository) {
        this.playerRepository = playerRepository;
        this.standingsRulesRepository = standingsRulesRepository;
    }

    @ApplicationModuleListener
    void onGameStarted(GameStarted event) {
        var players = event.players();
        for (int seat = 0; seat < players.size(); seat++) {
            var player = players.get(seat);
            playerRepository.upsertPlayer(event.gameId(), player.playerId(), player.playerName(), seat + 1);
        }
        var victory = event.victory();
        standingsRulesRepository.recordIfAbsent(
                event.gameId(), new GameStandingsRules(victory.standingsFormat(), victory.placementAwards()));
    }
}
