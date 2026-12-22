package io.github.temporalrift.game.shared.domain.event;

import java.util.UUID;

public record OpeningReady(UUID gameId, int eraNumber) {}
