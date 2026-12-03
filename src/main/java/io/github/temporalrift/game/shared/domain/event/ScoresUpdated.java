package io.github.temporalrift.game.shared.domain.event;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.Faction;

/**
 * Cross-module event: the scoring module recalculates scores for an era; the session module's
 * era-advancement saga reacts to it. Lives in {@code game.shared} - the neutral shared kernel - so
 * referencing it never creates a Spring Modulith module cycle. See {@link EventsDrawn} for the rationale.
 *
 * <p>A player has one credited entry per pass and, when an exclusive credit group suppressed some of its reasons,
 * one extra zero-point entry per suppressed occurrence. Every entry of a player carries the same {@code newTotal}.
 */
public record ScoresUpdated(UUID gameId, int eraNumber, List<ScoreUpdate> updates) {

    /**
     * @param suppressedBy the reason an exclusive credit group credited instead of this zero-point entry; null for a
     *     credited entry
     */
    public record ScoreUpdate(
            UUID playerId, Faction faction, int pointsDelta, String reason, String suppressedBy, int newTotal) {

        /** A credited entry. */
        public ScoreUpdate(UUID playerId, Faction faction, int pointsDelta, String reason, int newTotal) {
            this(playerId, faction, pointsDelta, reason, null, newTotal);
        }

        public boolean suppressed() {
            return suppressedBy != null;
        }
    }
}
