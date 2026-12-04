package io.github.temporalrift.game.scoring.domain.playerscore;

import java.util.Objects;

/**
 * One recorded score change.
 *
 * @param suppressedBy the reason an exclusive credit group credited instead of this zero-point entry; null for every
 *     credited entry
 */
public record ScoreEntry(int eraNumber, ScoreReason reason, int pointsDelta, int newTotal, ScoreReason suppressedBy) {

    public ScoreEntry {
        if (eraNumber < 1) {
            throw new InvalidScoreEraException(eraNumber);
        }
        Objects.requireNonNull(reason, "reason must not be null");
        if (suppressedBy != null && pointsDelta != 0) {
            throw new IllegalArgumentException("a suppressed entry must score 0 points");
        }
    }

    /** A credited entry. */
    public ScoreEntry(int eraNumber, ScoreReason reason, int pointsDelta, int newTotal) {
        this(eraNumber, reason, pointsDelta, newTotal, null);
    }
}
