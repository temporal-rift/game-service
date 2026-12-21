package io.github.temporalrift.game.action.application.port.in;

import java.util.UUID;

import io.github.temporalrift.game.action.domain.actionround.RoundPlan;

public interface SubmitRoundPlanUseCase {
    UUID handle(UUID gameId, int eraNumber, int roundNumber, RoundPlan plan);
}
