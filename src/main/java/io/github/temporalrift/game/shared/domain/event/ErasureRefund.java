package io.github.temporalrift.game.shared.domain.event;

import java.util.UUID;

public record ErasureRefund(UUID gameId, int eraNumber, UUID playerId, UUID eventId, UUID outcomeId) {}
