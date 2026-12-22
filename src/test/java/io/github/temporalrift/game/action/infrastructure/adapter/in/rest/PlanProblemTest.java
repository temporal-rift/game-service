package io.github.temporalrift.game.action.infrastructure.adapter.in.rest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.actionround.JammedPlayerException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanValidationException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForEraException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.UnknownActionTargetException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SealGameBudgetExhaustedException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraBudgetExhaustedException;
import io.github.temporalrift.game.action.infrastructure.adapter.in.rest.v1.model.ForesightMode;
import io.github.temporalrift.game.action.infrastructure.adapter.in.rest.v1.model.ForesightReservation;
import io.github.temporalrift.game.action.infrastructure.adapter.in.rest.v1.model.RoundPlanSpecial;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

class PlanProblemTest {
    private final UUID id = UUID.randomUUID();
    private final ActionExceptionHandler errors = new ActionExceptionHandler();

    @Test
    void slotAndCodeRemainPublicSafe() {
        var special = RoundPlan.Slot.SPECIAL;
        check(special, new JammedPlayerException(id), 422, "422-02");
        check(special, new SpecialActionEraBudgetExhaustedException(id, SpecialAction.FORESIGHT, 2), 409, "409-10");
        check(special, new SealGameBudgetExhaustedException(id, 2), 409, "409-10");
        check(special, new SpecialActionNotEligibleForRoundException(SpecialAction.ANNIHILATE, 1, 3), 422, "422-12");
        check(special, new SpecialActionNotEligibleForEraException(SpecialAction.CASCADE, 5), 422, "422-12");
        check(RoundPlan.Slot.CARD, new CardNotEligibleForRoundException(CardType.STALL, 5, 1), 422, "422-12");
        check(special, new UnknownActionTargetException(id), 422, "422-03");
        check(RoundPlan.Slot.CARD, new InvalidActionTargetException(id.toString()), 422, "422-03");
        var problem = errors.handlePlanValidation(new RoundPlanValidationException(special, "Invalid pair"));
        assertThat(problem.getProperties()).containsEntry("code", "422-05").containsEntry("slot", "SPECIAL");
    }

    private void check(RoundPlan.Slot slot, RuntimeException cause, int status, String code) {
        var problem = errors.handlePlanValidation(new RoundPlanValidationException(slot, cause));
        assertThat(problem.getStatus()).isEqualTo(status);
        assertThat(problem.getProperties()).containsEntry("code", code).containsEntry("slot", slot.name());
        assertThat(problem.getDetail()).doesNotContain(id.toString());
    }

    @Test
    void privateReservationIsPreservedForReceiptEquality() {
        var request = new RoundPlanSpecial(
                io.github.temporalrift.game.action.infrastructure.adapter.in.rest.v1.model.SpecialAction.FORESIGHT);
        var legacy = ActionController.toSpecialChoice(request);
        assertThat(legacy.foresightMode()).isNull();
        assertThat(legacy.reservation()).isNull();
        request.setForesightMode(ForesightMode.RESERVE);
        request.setReservation(new ForesightReservation(id, 1));
        var choice = ActionController.toSpecialChoice(request);
        assertThat(choice.foresightMode()).isEqualTo(RoundPlan.ForesightMode.RESERVE);
        assertThat(choice.reservation()).isEqualTo(new RoundPlan.Reservation(id, 1));
    }
}
