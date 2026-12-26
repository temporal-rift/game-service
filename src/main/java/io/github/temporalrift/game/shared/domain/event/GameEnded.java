package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.UUID;

/** Final banked marks for all original seats, including abandoned players. */
public record GameEnded(UUID gameId, String endReason, List<PlayerScoreResult> finalScores) {

    public record PlayerScoreResult(UUID playerId, String faction, int objectiveMarks) {}
}
