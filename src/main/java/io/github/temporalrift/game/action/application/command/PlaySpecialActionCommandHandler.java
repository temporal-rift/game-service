package io.github.temporalrift.game.action.application.command;

import java.time.Clock;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.action.application.ActionRoundEventPublication;
import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.ActivistMomentumEligibility;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.application.port.in.SubmitRoundActionUseCase.PlaySpecial;
import io.github.temporalrift.game.action.application.port.in.SubmitRoundActionUseCase.Result;
import io.github.temporalrift.game.action.domain.actionround.ActionFamily;
import io.github.temporalrift.game.action.domain.actionround.FactionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.InvalidSpecialActionException;
import io.github.temporalrift.game.action.domain.actionround.JammedPlayerException;
import io.github.temporalrift.game.action.domain.actionround.RoundNotFoundException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionRoundRules;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionRoundWindows;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistEraState;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeTargetNotEligibleException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeUnavailableException;
import io.github.temporalrift.game.action.domain.activisterastate.ProbabilityInfluenceSignature;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.playerstate.PlayerStateNotFoundException;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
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
class PlaySpecialActionCommandHandler {

    private final ActionRoundRepository actionRoundRepository;

    private final PlayerStateRepository playerStateRepository;

    private final ActivistEraStateRepository activistEraStateRepository;

    private final SpecialActionEraUsageRepository specialActionEraUsageRepository;

    private final SealGameUsageRepository sealGameUsageRepository;

    private final ActionEventPublisher actionEventPublisher;

    private final ActionTargetValidator actionTargetValidator;
    private final ActivistMomentumEligibility momentumEligibility;

    private final GameParticipantValidator gameParticipantValidator;

    private final StalledEventTargetLock stalledEventTargetLock;

    private final GameRulesPort gameRules;
    private final GameEraLimits eraLimits;

    private final Clock clock;

    PlaySpecialActionCommandHandler(
            ActionRoundRepository actionRoundRepository,
            PlayerStateRepository playerStateRepository,
            ActivistEraStateRepository activistEraStateRepository,
            SpecialActionEraUsageRepository specialActionEraUsageRepository,
            SealGameUsageRepository sealGameUsageRepository,
            ActionEventPublisher actionEventPublisher,
            ActionTargetValidator actionTargetValidator,
            ActivistMomentumEligibility momentumEligibility,
            GameParticipantValidator gameParticipantValidator,
            StalledEventTargetLock stalledEventTargetLock,
            GameRulesPort gameRules,
            GameEraLimits eraLimits,
            Clock clock) {
        this.actionRoundRepository = actionRoundRepository;
        this.playerStateRepository = playerStateRepository;
        this.activistEraStateRepository = activistEraStateRepository;
        this.specialActionEraUsageRepository = specialActionEraUsageRepository;
        this.sealGameUsageRepository = sealGameUsageRepository;
        this.actionEventPublisher = actionEventPublisher;
        this.actionTargetValidator = actionTargetValidator;
        this.momentumEligibility = momentumEligibility;
        this.gameParticipantValidator = gameParticipantValidator;
        this.stalledEventTargetLock = stalledEventTargetLock;
        this.gameRules = gameRules;
        this.eraLimits = eraLimits;
        this.clock = clock;
    }

    @Transactional
    public Result handle(PlaySpecial command) {
        validateTarget(command);
        var round = actionRoundRepository
                .findByGameIdAndEraNumberAndRoundNumberWithLock(
                        command.gameId(), command.eraNumber(), command.roundNumber())
                .orElseThrow(
                        () -> new RoundNotFoundException(command.gameId(), command.eraNumber(), command.roundNumber()));
        var playerState = playerStateRepository
                .findByGameIdAndPlayerId(command.gameId(), command.playerId())
                .orElseThrow(() -> new PlayerStateNotFoundException(command.gameId(), command.playerId()));
        var action = validateAndReserve(command, playerState);
        var allSubmitted = round.submit(action);
        actionRoundRepository.save(round);
        ActionRoundEventPublication.publish(round, actionEventPublisher, clock);

        return new Result(
                command.gameId(), command.eraNumber(), command.roundNumber(), command.playerId(), allSubmitted);
    }

    void validateTarget(PlaySpecial command) {
        // THREAD's and REWEAVE's targets are not-yet-resolved outcomes in the current era, validated the same way
        // as every other current-era-targeting special. Whether they are still live is verified downstream by
        // timeline-service's chain saga.
        actionTargetValidator.validate(
                command.gameId(), command.eraNumber(), command.targetEventId(), command.targetOutcomeId());
    }

    SubmittedAction.SpecialActionSubmission validateAndReserve(PlaySpecial command, PlayerState playerState) {
        return validateAndReserve(command, playerState, false);
    }

    SubmittedAction.SpecialActionSubmission validateAndReserve(
            PlaySpecial command, PlayerState playerState, boolean objective) {
        var faction = playerState.faction();
        if (faction == null) {
            throw new FactionRequiredException(command.playerId());
        }
        // Cross-aggregate eligibility: ActionRound has no visibility into PlayerState, so it cannot
        // verify faction/jammed itself. Resolved here, in the same transaction as the round submission.
        if (playerState.isJammed()) {
            throw new JammedPlayerException(command.playerId());
        }
        if (!faction.hasSpecialAction(command.specialAction())) {
            throw new InvalidSpecialActionException(faction, command.specialAction());
        }
        // A stalled event cannot be targeted for the rest of its era. Rejected here, before any
        // era/game usage claim below, so nothing is spent. Null event targets (CORRUPT, EXPOSE,
        // OBSCURE, TAPESTRY) return immediately.
        stalledEventTargetLock.requireEventNotStalled(
                command.gameId(), command.eraNumber(), command.roundNumber(), command.targetEventId());
        var action = new SubmittedAction.SpecialActionSubmission(
                command.playerId(),
                faction,
                command.specialAction(),
                command.sourceEventId(),
                command.sourceOutcomeId(),
                command.targetEventId(),
                command.targetOutcomeId(),
                command.targetPlayerId());
        // The target-independent rules reject in the order the round-open availability report names them:
        // declaration window, era, round, then the game budget and finally the era budget. A client told a
        // special is unavailable for a reason therefore gets that same reason from a submission.
        action.validateEligibility(
                command.eraNumber(),
                command.roundNumber(),
                eraLimits.maxEras(command.gameId()),
                new SpecialActionRoundWindows(gameRules.annihilateEarliestRound(), gameRules.factionBetLatestRound()));
        if (SpecialActionRoundRules.exposeOutsideItsRound(command.specialAction(), command.roundNumber())) {
            throw new ExposeUnavailableException();
        }
        if (command.specialAction() == SpecialAction.SEAL) {
            // Game-wide Seal accounting is derived from the durable era-usage rows rather than a second
            // write: eras run sequentially and the era claim below persists the new use on success, so the
            // observed count stays exact and rejected submissions spend nothing anywhere.
            var acceptedSeals = sealGameUsageRepository.countAcceptedSeals(command.gameId(), command.playerId());
            SealGameUsage.reconstitute(UUID.randomUUID(), command.gameId(), command.playerId(), acceptedSeals)
                    .claim(gameRules.sealMaxUsesPerGame());
        }
        SpecialActionEraUsage usage = null;
        if (objective && command.specialAction() == SpecialAction.FORESIGHT) {
            return action;
        }
        if (gameRules.onceEraBudgetedSpecials().contains(command.specialAction())
                || (objective && command.specialAction() == SpecialAction.FULFILLMENT)) {
            usage = specialActionEraUsageRepository
                    .findByGameIdAndEraNumberAndPlayerId(command.gameId(), command.eraNumber(), command.playerId())
                    .orElseGet(() -> new SpecialActionEraUsage(
                            UUID.randomUUID(), command.gameId(), command.eraNumber(), command.playerId()));
            usage.claim(command.specialAction());
        }
        // Structural shape (target fields, self-targeting) must be confirmed before any target-specific
        // processing below reads those fields — recordExpose() in particular does a real round-1 lookup and
        // can persist ActivistEraState for a submission round.submit() would otherwise reject.
        action.validate(command.eraNumber(), command.roundNumber());
        if (command.specialAction() == SpecialAction.EXPOSE && faction == Faction.ACTIVISTS) {
            recordExpose(command);
        }
        if (command.specialAction() == SpecialAction.CORRUPT) {
            gameParticipantValidator.requireParticipant(command.gameId(), command.targetPlayerId());
        }
        if (usage != null) {
            specialActionEraUsageRepository.save(usage);
        }
        return action;
    }

    private void recordExpose(PlaySpecial command) {
        var targetPlayerId = command.targetPlayerId();
        var targetAction = actionRoundRepository
                .findByGameIdAndEraNumberAndRoundNumber(command.gameId(), command.eraNumber(), 1)
                .flatMap(round -> round.submittedActions().stream()
                        .filter(action ->
                                action.playerId().equals(targetPlayerId) && action.family() == ActionFamily.CARD)
                        .findFirst())
                .filter(action -> action.family() == ActionFamily.CARD)
                .filter(action -> action.publicCategory()
                        .filter(CardCategory.PROBABILITY_SHIFTER::equals)
                        .isPresent())
                .orElseThrow(() -> new ExposeTargetNotEligibleException(targetPlayerId));
        var signature = ProbabilityInfluenceSignature.from(targetAction).orElse(null);
        var state = activistEraStateRepository
                .findByGameIdAndEraNumberAndActivistPlayerId(command.gameId(), command.eraNumber(), command.playerId())
                .orElseGet(() -> new ActivistEraState(
                        UUID.randomUUID(),
                        command.gameId(),
                        command.eraNumber(),
                        command.playerId(),
                        momentumEligibility.isEligible(command.gameId(), command.eraNumber(), command.playerId())));
        state.expose(targetPlayerId, signature);
        activistEraStateRepository.save(state);
    }
}
