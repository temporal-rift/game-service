package io.github.temporalrift.game.action.domain.event;

import java.util.UUID;

public record RoundParticipantReady(UUID gameId, int eraNumber, int roundNumber, UUID playerId)
        implements ActionEventPayload {}
