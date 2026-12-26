package io.github.temporalrift.game.session.domain.game;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class GameFixtures {
    private GameFixtures() {}

    public static Game resolvedGame(
            UUID id, UUID lobbyId, List<UUID> deck, int era, int cascadeCount, GameStatus status) {
        Set<UUID> cascades = new HashSet<>();
        for (int i = 0; i < cascadeCount; i++) {
            cascades.add(new UUID(0, i + 1L));
        }
        var progress = new GameProgress(era, cascades, false, List.of(), Map.of(), status, era);
        return Game.reconstitute(id, lobbyId, deck, progress);
    }
}
