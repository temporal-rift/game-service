package io.github.temporalrift.game.scoring.domain.event;

import java.util.UUID;

/**
 * What one non-cancelled Mimic copied at its round's close: {@code copied} when another player's inward transfer to
 * the named outcome was found, and {@code tookEffect} when that copy moved the outcome's weight.
 */
public record MimicCopyResolved(
        UUID gameId,
        int eraNumber,
        int roundNumber,
        UUID mimickingPlayerId,
        UUID targetEventId,
        UUID targetOutcomeId,
        boolean copied,
        boolean tookEffect) {}
