package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.EraPlacementCommand;
import io.github.temporalrift.game.session.domain.port.out.EraPlacementPort;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;

@Component
class EraPlacementAdapter implements EraPlacementPort {

    private final EraPlacementCommand eraPlacementCommand;

    EraPlacementAdapter(EraPlacementCommand eraPlacementCommand) {
        this.eraPlacementCommand = eraPlacementCommand;
    }

    @Override
    public Map<UUID, MatchPoints> place(UUID gameId, int eraNumber, Set<UUID> abandonedPlayerIds) {
        var matchPoints = new LinkedHashMap<UUID, MatchPoints>();
        for (var seat : eraPlacementCommand.place(gameId, eraNumber, abandonedPlayerIds)) {
            matchPoints.put(seat.playerId(), seat.matchPoints());
        }
        return matchPoints;
    }
}
