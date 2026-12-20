package io.github.temporalrift.game.action.domain.event;

import java.util.UUID;

import io.github.temporalrift.game.action.domain.actionround.RoundPlanSnapshot;

public record ActorRoundPlanLocked(UUID gameId, int eraNumber, int roundNumber, RoundPlanSnapshot plan)
        implements ActionEventPayload {}
