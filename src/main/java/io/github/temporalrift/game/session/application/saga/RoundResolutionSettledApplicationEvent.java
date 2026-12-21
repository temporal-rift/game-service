package io.github.temporalrift.game.session.application.saga;

import java.util.UUID;

/** A complete two-slot round has been authoritatively settled by timeline. */
public record RoundResolutionSettledApplicationEvent(UUID gameId, int eraNumber, int roundNumber) {}
