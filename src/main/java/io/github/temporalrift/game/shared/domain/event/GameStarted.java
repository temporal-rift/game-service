package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

/**
 * The game's roster is fixed here: {@code players} in seat order, each with the name chosen in the lobby.
 * The objective mark rules are fixed for the lifetime of the game.
 */
public record GameStarted(
        UUID gameId,
        UUID lobbyId,
        List<Player> players,
        int totalFactions,
        int deckSize,
        ActionMode actionMode,
        ObjectiveMarkRules objectiveMarkRules) {

    public GameStarted {
        players = List.copyOf(players);
        actionMode = actionMode == null ? ActionMode.SINGLE_SLOT : actionMode;
    }

    public record Player(UUID playerId, String playerName) {}
}
