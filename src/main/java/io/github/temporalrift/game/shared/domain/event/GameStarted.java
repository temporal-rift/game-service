package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/**
 * The game's roster is fixed here: {@code players} in seat order, each with the name chosen in the lobby.
 * {@code victory} says how the game is won.
 */
public record GameStarted(
        UUID gameId,
        UUID lobbyId,
        List<Player> players,
        int totalFactions,
        int deckSize,
        VictoryRules victory,
        ActionMode actionMode,
        ObjectiveMarkRules objectiveMarkRules) {

    public GameStarted(
            UUID gameId, UUID lobbyId, List<Player> players, int totalFactions, int deckSize, VictoryRules victory) {
        this(gameId, lobbyId, players, totalFactions, deckSize, victory, ActionMode.SINGLE_SLOT, null);
    }

    public GameStarted {
        players = List.copyOf(players);
        Objects.requireNonNull(victory, "victory must not be null");
        actionMode = actionMode == null ? ActionMode.SINGLE_SLOT : actionMode;
    }

    public record Player(UUID playerId, String playerName) {}

    /**
     * @param placementAwards match points per era place; null unless the format is era placement
     * @param winScoreThreshold the normal-victory threshold; null while normal victory is off
     */
    public record VictoryRules(
            StandingsFormat standingsFormat,
            List<Integer> placementAwards,
            boolean normalVictory,
            Integer winScoreThreshold) {

        public VictoryRules {
            Objects.requireNonNull(standingsFormat, "standingsFormat must not be null");
            placementAwards = placementAwards == null ? null : List.copyOf(placementAwards);
        }

        public static VictoryRules of(
                StandingsFormat format, List<Integer> awards, boolean normalVictory, int winScoreThreshold) {
            return new VictoryRules(
                    format,
                    format == StandingsFormat.ERA_PLACEMENT ? awards : null,
                    normalVictory,
                    normalVictory ? winScoreThreshold : null);
        }
    }
}
