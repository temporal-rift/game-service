package io.github.temporalrift.game.shared.application;

import java.util.UUID;

@FunctionalInterface
public interface GameEraLimits {
    int maxEras(UUID gameId);
}
