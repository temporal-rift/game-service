package io.github.temporalrift.game.session.domain.event;

import java.util.UUID;

/** Victory by last player standing. */
public record WinConditionMet(UUID gameId, UUID winnerId, String faction, int objectiveMarks) {
    public static WinConditionMet survivor(UUID gameId, UUID winnerId, String faction, int marks) {
        return new WinConditionMet(gameId, winnerId, faction, marks);
    }
}
