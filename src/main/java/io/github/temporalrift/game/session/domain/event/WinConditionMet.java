package io.github.temporalrift.game.session.domain.event;

import java.util.List;
import java.util.UUID;

/** Only a last-player-standing victory carries the winner's banked marks. */
public record WinConditionMet(
        UUID gameId,
        UUID winnerId,
        String faction,
        Integer finalScore,
        String winType,
        List<String> winConditions,
        Integer objectiveMarks) {
    public WinConditionMet(
            UUID gameId, UUID winnerId, String faction, int finalScore, String winType, List<String> winConditions) {
        this(gameId, winnerId, faction, finalScore, winType, winConditions, null);
    }

    public static WinConditionMet survivor(UUID gameId, UUID winnerId, String faction, int marks) {
        return new WinConditionMet(gameId, winnerId, faction, null, "LAST_PLAYER_STANDING", null, marks);
    }

    public WinConditionMet {
        winConditions = winConditions == null ? null : List.copyOf(winConditions);
    }
}
