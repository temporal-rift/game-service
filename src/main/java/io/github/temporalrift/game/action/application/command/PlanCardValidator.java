package io.github.temporalrift.game.action.application.command;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Service;

import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.domain.CardNotInHandException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.model.CardType;

@Service
@ConditionalOnBean({ActionRoundRepository.class, PlayerStateRepository.class})
class PlanCardValidator {
    private final ActionTargetValidator actionTargetValidator;

    private final GameParticipantValidator gameParticipantValidator;

    private final StalledEventTargetLock stalledEventTargetLock;

    private final GameEraLimits eraLimits;

    PlanCardValidator(
            ActionTargetValidator actionTargetValidator,
            GameParticipantValidator gameParticipantValidator,
            StalledEventTargetLock stalledEventTargetLock,
            GameEraLimits eraLimits) {
        this.actionTargetValidator = actionTargetValidator;
        this.gameParticipantValidator = gameParticipantValidator;
        this.stalledEventTargetLock = stalledEventTargetLock;
        this.eraLimits = eraLimits;
    }

    SubmittedAction.CardAction validate(
            UUID gameId, int eraNumber, int roundNumber, RoundPlan plan, PlayerState playerState) {
        var choice = plan.card();
        var targets = choice.nullifyTargets() == null
                ? null
                : choice.nullifyTargets().stream()
                        .map(RoundPlan.SlotTarget::playerId)
                        .toList();
        var submittedCard = playerState.hand().stream()
                .filter(card -> card.cardInstanceId().equals(choice.cardInstanceId()))
                .findFirst()
                .orElseThrow(() -> new CardNotInHandException(choice.cardInstanceId()));
        var currentEraEventIds = actionTargetValidator.validateCardTargets(
                gameId,
                eraNumber,
                choice.targetEventId(),
                choice.targetEventIds(),
                choice.sourceOutcomeId(),
                choice.targetOutcomeId());
        var action = new SubmittedAction.CardAction(
                plan.playerId(),
                choice.cardInstanceId(),
                submittedCard.cardType(),
                submittedCard.grade(),
                choice.targetEventId(),
                choice.targetEventIds(),
                choice.sourceOutcomeId(),
                choice.targetOutcomeId(),
                choice.targetPlayerId(),
                targets,
                choice.disguiseCategory());
        action.validateFinalEra(eraNumber, roundNumber, eraLimits.maxEras(gameId));
        action.validateCurrentEraTargets(currentEraEventIds);
        if (submittedCard.cardType() != CardType.SCAN) {
            stalledEventTargetLock.requireEventNotStalled(gameId, eraNumber, roundNumber, choice.targetEventId());
        }
        actionTargetValidator.validateTraceTargetInPrecedingRound(
                gameId, eraNumber, roundNumber, submittedCard.cardType(), choice.targetEventId());
        gameParticipantValidator.requireParticipant(gameId, choice.targetPlayerId());
        gameParticipantValidator.requireParticipants(gameId, targets);
        return action;
    }
}
