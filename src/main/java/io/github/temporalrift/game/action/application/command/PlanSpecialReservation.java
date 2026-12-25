package io.github.temporalrift.game.action.application.command;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Service;

import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.ActivistMomentumEligibility;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.domain.actionround.ActionFamily;
import io.github.temporalrift.game.action.domain.actionround.FactionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.InvalidSpecialActionException;
import io.github.temporalrift.game.action.domain.actionround.JammedPlayerException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionRoundRules;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionRoundWindows;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistEraState;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeTargetNotEligibleException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeUnavailableException;
import io.github.temporalrift.game.action.domain.activisterastate.ProbabilityInfluenceSignature;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.action.domain.port.out.SealGameUsageRepository;
import io.github.temporalrift.game.action.domain.port.out.SpecialActionEraUsageRepository;
import io.github.temporalrift.game.action.domain.specialactionerausage.SealGameUsage;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraUsage;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@Service
@ConditionalOnBean({ActionRoundRepository.class, PlayerStateRepository.class})
class PlanSpecialReservation {
    private final ActionRoundRepository actionRoundRepository;

    private final ActivistEraStateRepository activistEraStateRepository;

    private final SpecialActionEraUsageRepository specialActionEraUsageRepository;

    private final SealGameUsageRepository sealGameUsageRepository;

    private final ActionTargetValidator actionTargetValidator;
    private final ActivistMomentumEligibility momentumEligibility;

    private final GameParticipantValidator gameParticipantValidator;

    private final StalledEventTargetLock stalledEventTargetLock;

    private final GameRulesPort gameRules;
    private final GameEraLimits eraLimits;

    PlanSpecialReservation(
            ActionRoundRepository actionRoundRepository,
            ActivistEraStateRepository activistEraStateRepository,
            SpecialActionEraUsageRepository specialActionEraUsageRepository,
            SealGameUsageRepository sealGameUsageRepository,
            ActionTargetValidator actionTargetValidator,
            ActivistMomentumEligibility momentumEligibility,
            GameParticipantValidator gameParticipantValidator,
            StalledEventTargetLock stalledEventTargetLock,
            GameRulesPort gameRules,
            GameEraLimits eraLimits) {
        this.actionRoundRepository = actionRoundRepository;
        this.activistEraStateRepository = activistEraStateRepository;
        this.specialActionEraUsageRepository = specialActionEraUsageRepository;
        this.sealGameUsageRepository = sealGameUsageRepository;
        this.actionTargetValidator = actionTargetValidator;
        this.momentumEligibility = momentumEligibility;
        this.gameParticipantValidator = gameParticipantValidator;
        this.stalledEventTargetLock = stalledEventTargetLock;
        this.gameRules = gameRules;
        this.eraLimits = eraLimits;
    }

    SubmittedAction.SpecialActionSubmission validateAndReserve(
            UUID gameId, int eraNumber, int roundNumber, RoundPlan plan, PlayerState playerState) {
        var choice = plan.special();
        actionTargetValidator.validate(gameId, eraNumber, choice.targetEventId(), choice.targetOutcomeId());
        var faction = playerState.faction();
        if (faction == null) {
            throw new FactionRequiredException(plan.playerId());
        }
        // Cross-aggregate eligibility: ActionRound has no visibility into PlayerState, so it cannot
        // verify faction/jammed itself. Resolved here, in the same transaction as the round submission.
        if (playerState.isJammed()) {
            throw new JammedPlayerException(plan.playerId());
        }
        if (!faction.hasSpecialAction(choice.specialAction())) {
            throw new InvalidSpecialActionException(faction, choice.specialAction());
        }
        // A stalled event cannot be targeted for the rest of its era. Rejected here, before any
        // era/game usage claim below, so nothing is spent. Null event targets (CORRUPT, EXPOSE,
        // OBSCURE, TAPESTRY) return immediately.
        stalledEventTargetLock.requireEventNotStalled(gameId, eraNumber, roundNumber, choice.targetEventId());
        var action = new SubmittedAction.SpecialActionSubmission(
                plan.playerId(),
                faction,
                choice.specialAction(),
                null,
                null,
                choice.targetEventId(),
                choice.targetOutcomeId(),
                choice.targetPlayerId());
        // The target-independent rules reject in the order the round-open availability report names them:
        // declaration window, era, round, then the game budget and finally the era budget. A client told a
        // special is unavailable for a reason therefore gets that same reason from a submission.
        action.validateEligibility(
                eraNumber,
                roundNumber,
                eraLimits.maxEras(gameId),
                new SpecialActionRoundWindows(gameRules.annihilateEarliestRound(), gameRules.factionBetLatestRound()));
        if (SpecialActionRoundRules.exposeOutsideItsRound(choice.specialAction(), roundNumber)) {
            throw new ExposeUnavailableException();
        }
        if (choice.specialAction() == SpecialAction.SEAL) {
            // Game-wide Seal accounting is derived from the durable era-usage rows rather than a second
            // write: eras run sequentially and the era claim below persists the new use on success, so the
            // observed count stays exact and rejected submissions spend nothing anywhere.
            var acceptedSeals = sealGameUsageRepository.countAcceptedSeals(gameId, plan.playerId());
            SealGameUsage.reconstitute(UUID.randomUUID(), gameId, plan.playerId(), acceptedSeals)
                    .claim(gameRules.sealMaxUsesPerGame());
        }
        SpecialActionEraUsage usage = null;
        if (choice.specialAction() == SpecialAction.FORESIGHT) {
            return action;
        }
        if (gameRules.onceEraBudgetedSpecials().contains(choice.specialAction())
                || choice.specialAction() == SpecialAction.FULFILLMENT) {
            usage = specialActionEraUsageRepository
                    .findByGameIdAndEraNumberAndPlayerId(gameId, eraNumber, plan.playerId())
                    .orElseGet(() -> new SpecialActionEraUsage(UUID.randomUUID(), gameId, eraNumber, plan.playerId()));
            usage.claim(choice.specialAction());
        }
        action.validate(eraNumber, roundNumber);
        if (choice.specialAction() == SpecialAction.EXPOSE && faction == Faction.ACTIVISTS) {
            recordExpose(gameId, eraNumber, plan.playerId(), choice.targetPlayerId());
        }
        if (choice.specialAction() == SpecialAction.CORRUPT) {
            gameParticipantValidator.requireParticipant(gameId, choice.targetPlayerId());
        }
        if (usage != null) {
            specialActionEraUsageRepository.save(usage);
        }
        return action;
    }

    private void recordExpose(UUID gameId, int eraNumber, UUID playerId, UUID targetPlayerId) {
        var targetAction = actionRoundRepository
                .findByGameIdAndEraNumberAndRoundNumber(gameId, eraNumber, 1)
                .flatMap(round -> round.submittedActions().stream()
                        .filter(action ->
                                action.playerId().equals(targetPlayerId) && action.family() == ActionFamily.CARD)
                        .findFirst())
                .filter(action -> action.publicCategory()
                        .filter(CardCategory.PROBABILITY_SHIFTER::equals)
                        .isPresent())
                .orElseThrow(() -> new ExposeTargetNotEligibleException(targetPlayerId));
        var signature = ProbabilityInfluenceSignature.from(targetAction).orElse(null);
        var state = activistEraStateRepository
                .findByGameIdAndEraNumberAndActivistPlayerId(gameId, eraNumber, playerId)
                .orElseGet(() -> new ActivistEraState(
                        UUID.randomUUID(),
                        gameId,
                        eraNumber,
                        playerId,
                        momentumEligibility.isEligible(gameId, eraNumber, playerId)));
        state.expose(targetPlayerId, signature);
        activistEraStateRepository.save(state);
    }
}
