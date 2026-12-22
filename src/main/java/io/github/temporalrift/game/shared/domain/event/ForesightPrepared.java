package io.github.temporalrift.game.shared.domain.event;

import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ObjectiveState.Reservation;

/** Effective preparation after simultaneous slot cancellation. */
public record ForesightPrepared(UUID gameId, int eraNumber, UUID playerId, Reservation reservation) {}
