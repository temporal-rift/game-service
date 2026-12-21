package io.github.temporalrift.game.action.domain.event;

import java.util.UUID;

/** Internal readiness fact. The public integration representation contains only round coordinates. */
public record RoundPlanAccepted(UUID gameId, int eraNumber, int roundNumber, UUID playerId) {}
