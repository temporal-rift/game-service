package io.github.temporalrift.game.scoring.application.listener;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.event.FactionAssigned;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.Faction;

/** Projects the starting roster in seat order for the scoring API. */
@Component
class ScoringReadProjectionEventListener {

    private final ScoringPlayerRepository playerRepository;

    ScoringReadProjectionEventListener(ScoringPlayerRepository playerRepository) {
        this.playerRepository = playerRepository;
    }

    @ApplicationModuleListener
    void onFactionAssigned(FactionAssigned event) {
        Faction.tryParse(event.faction())
                .ifPresent(faction -> playerRepository.upsertPlayerFaction(event.gameId(), event.playerId(), faction));
    }

    @ApplicationModuleListener
    void onGameStarted(GameStarted event) {
        var players = event.players();
        for (int seat = 0; seat < players.size(); seat++) {
            var player = players.get(seat);
            playerRepository.upsertPlayer(event.gameId(), player.playerId(), player.playerName(), seat + 1);
        }
    }
}
