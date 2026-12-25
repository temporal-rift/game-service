package io.github.temporalrift.game.action.application.command;

import java.time.Clock;
import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.action.application.ActionRoundEventPublication;
import io.github.temporalrift.game.action.application.port.in.SubmitRoundPlanUseCase;
import io.github.temporalrift.game.action.domain.CardNotInHandException;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForActionRoundException;
import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.DeclarationSpecialActionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.FactionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.actionround.InvalidSpecialActionException;
import io.github.temporalrift.game.action.domain.actionround.JammedPlayerException;
import io.github.temporalrift.game.action.domain.actionround.ObjectiveEligibility;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanConflictException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanValidationException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForEraException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.actionround.UnknownActionTargetException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeTargetNotEligibleException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeUnavailableException;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.playerstate.PlayerStateNotFoundException;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.action.domain.specialactionerausage.SealGameBudgetExhaustedException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraBudgetExhaustedException;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@Service
@ConditionalOnBean({ActionRoundRepository.class, PlayerStateRepository.class})
class SubmitRoundPlanCommandHandler implements SubmitRoundPlanUseCase {
    private final ActionRoundRepository rounds;
    private final PlayerStateRepository players;
    private final PlanCardValidator cards;
    private final PlanSpecialReservation specials;
    private final ActionEventPublisher events;
    private final Clock clock;
    private final ObjectiveStateRepository states;

    SubmitRoundPlanCommandHandler(
            ActionRoundRepository rounds,
            PlayerStateRepository players,
            PlanCardValidator cards,
            PlanSpecialReservation specials,
            ActionEventPublisher events,
            ObjectiveStateRepository states,
            Clock clock) {
        this.states = states;
        this.rounds = rounds;
        this.players = players;
        this.cards = cards;
        this.specials = specials;
        this.events = events;
        this.clock = clock;
    }

    @Override
    @Transactional
    public UUID handle(UUID gameId, int eraNumber, int roundNumber, RoundPlan plan) {
        var round = rounds.findByGameIdAndEraNumberAndRoundNumberWithLock(gameId, eraNumber, roundNumber);
        var player = players.findByGameIdAndPlayerId(gameId, plan.playerId())
                .orElseThrow(() -> new PlayerStateNotFoundException(gameId, plan.playerId()));
        var lockedRound =
                round.orElseThrow(() -> new RoundPlanConflictException("This round no longer accepts your plan"));
        var receivedAt = clock.instant();
        if (lockedRound.isAcceptedReplay(plan, receivedAt)) {
            return plan.planId();
        }
        var eligibility = states.lockState(gameId)
                .map(state -> new ObjectiveEligibility(state, plan.playerId(), roundNumber))
                .orElseThrow(() -> new RoundPlanConflictException("The opening is not available"));
        eligibility.requireOpening(eraNumber);
        var card = plan.card() == null ? null : validateCard(gameId, eraNumber, roundNumber, plan, player, eligibility);
        var special = plan.special() == null ? null : validateSpecial(lockedRound, plan, player, card, eligibility);
        lockedRound.acceptPlan(plan, card, special, receivedAt);
        if (plan.special() != null) {
            eligibility.commit(plan.special());
            states.saveState(gameId, eligibility.state());
        }
        if (card != null) {
            player.removeCard(card.cardInstanceId());
            players.save(player);
        }
        rounds.save(lockedRound);
        ActionRoundEventPublication.publish(lockedRound, events, clock);
        return plan.planId();
    }

    private SubmittedAction.CardAction validateCard(
            UUID gameId,
            int eraNumber,
            int roundNumber,
            RoundPlan plan,
            PlayerState player,
            ObjectiveEligibility eligibility) {
        try {
            var card = cards.validate(gameId, eraNumber, roundNumber, plan, player);
            eligibility.validateCard(card);
            card.validate(eraNumber, roundNumber);
            return card;
        } catch (CardNotInHandException
                | InvalidActionTargetException
                | UnknownActionTargetException
                | CardNotEligibleForActionRoundException
                | CardNotEligibleForRoundException ex) {
            throw new RoundPlanValidationException(RoundPlan.Slot.CARD, ex);
        }
    }

    private SubmittedAction.SpecialActionSubmission validateSpecial(
            ActionRound round,
            RoundPlan plan,
            PlayerState player,
            SubmittedAction.CardAction card,
            ObjectiveEligibility eligibility) {
        if (round.submittedActions().stream()
                .anyMatch(action -> action.playerId().equals(plan.playerId()))) {
            throw new RoundPlanValidationException(
                    RoundPlan.Slot.SPECIAL, "The declaration already occupies the special slot");
        }
        var choice = plan.special();
        if (card != null && card.cardType() == CardType.STALL && choice.specialAction() == SpecialAction.ANNIHILATE) {
            throw new RoundPlanValidationException(RoundPlan.Slot.SPECIAL, "Annihilate and Stall cannot share a plan");
        }
        try {
            eligibility.validate(choice);
            return specials.validateAndReserve(round.gameId(), round.eraNumber(), round.roundNumber(), plan, player);
        } catch (JammedPlayerException
                | InvalidSpecialActionException
                | FactionRequiredException
                | InvalidActionTargetException
                | UnknownActionTargetException
                | DeclarationSpecialActionRequiredException
                | SpecialActionNotEligibleForEraException
                | SpecialActionNotEligibleForRoundException
                | ExposeTargetNotEligibleException
                | ExposeUnavailableException
                | SpecialActionEraBudgetExhaustedException
                | SealGameBudgetExhaustedException ex) {
            throw new RoundPlanValidationException(RoundPlan.Slot.SPECIAL, ex);
        }
    }
}
