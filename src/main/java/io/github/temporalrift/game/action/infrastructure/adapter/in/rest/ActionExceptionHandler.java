package io.github.temporalrift.game.action.infrastructure.adapter.in.rest;

import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import io.github.temporalrift.game.action.domain.CardNotInHandException;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundClosedException;
import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForActionRoundException;
import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.DeclarationSpecialActionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.DuplicateSubmissionException;
import io.github.temporalrift.game.action.domain.actionround.FactionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.actionround.InvalidSpecialActionException;
import io.github.temporalrift.game.action.domain.actionround.JammedPlayerException;
import io.github.temporalrift.game.action.domain.actionround.RoundNotFoundException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanConflictException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanValidationException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForEraException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.UnknownActionTargetException;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistDeclarationAlreadyRecordedException;
import io.github.temporalrift.game.action.domain.activisterastate.DeclarationWindowClosedException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeAlreadyRecordedException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeTargetNotEligibleException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeUnavailableException;
import io.github.temporalrift.game.action.domain.activisterastate.MomentumNotEligibleException;
import io.github.temporalrift.game.action.domain.declarationphase.DeclarationAlreadyDecidedException;
import io.github.temporalrift.game.action.domain.handselection.HandSelectionAlreadyResolvedException;
import io.github.temporalrift.game.action.domain.handselection.HandSelectionNotOpenException;
import io.github.temporalrift.game.action.domain.handselection.InvalidHandSelectionException;
import io.github.temporalrift.game.action.domain.paradoxresolutionphase.CardNotEligibleForParadoxResolutionException;
import io.github.temporalrift.game.action.domain.paradoxresolutionphase.DuplicateParadoxResolutionSubmissionException;
import io.github.temporalrift.game.action.domain.paradoxresolutionphase.ParadoxResolutionPhaseNotOpenException;
import io.github.temporalrift.game.action.domain.paradoxresolutionphase.ParadoxResolutionTargetNotAffectedException;
import io.github.temporalrift.game.action.domain.playerstate.PlayerStateNotFoundException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SealGameBudgetExhaustedException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraBudgetExhaustedException;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.rest.ProblemDetails;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.rest.RestAdviceOrder;

@Order(RestAdviceOrder.MODULE)
@RestControllerAdvice(basePackageClasses = ActionController.class)
class ActionExceptionHandler {
    private static final String EXHAUSTED = "409-10";

    @ExceptionHandler(DeclarationAlreadyDecidedException.class)
    ProblemDetail handleDeclarationAlreadyDecided(DeclarationAlreadyDecidedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-04");
    }

    @ExceptionHandler({RoundNotFoundException.class, PlayerStateNotFoundException.class})
    ProblemDetail handleNotFound(RuntimeException ex) {
        return ProblemDetails.of(HttpStatus.NOT_FOUND, ex.getMessage(), "404-01");
    }

    @ExceptionHandler(RoundPlanValidationException.class)
    ProblemDetail handlePlanValidation(RoundPlanValidationException ex) {
        var cause = ex.getCause();
        boolean exhausted = cause instanceof SpecialActionEraBudgetExhaustedException
                || cause instanceof SealGameBudgetExhaustedException;
        var code = exhausted ? EXHAUSTED : validationCode(ex);
        var status = exhausted ? HttpStatus.CONFLICT : HttpStatus.UNPROCESSABLE_CONTENT;
        var problem = ProblemDetails.of(status, "The selected slot is unavailable for this plan", code);
        problem.setProperty("slot", ex.slot().name());
        return problem;
    }

    private static String validationCode(RoundPlanValidationException failure) {
        var cause = failure.getCause();
        if (cause instanceof JammedPlayerException) {
            return "422-02";
        }
        if (cause instanceof CardNotEligibleForRoundException
                || cause instanceof SpecialActionNotEligibleForEraException
                || cause instanceof SpecialActionNotEligibleForRoundException) {
            return "422-12";
        }
        if (cause instanceof InvalidActionTargetException
                || cause instanceof UnknownActionTargetException
                || cause instanceof ExposeTargetNotEligibleException) {
            return "422-03";
        }
        return failure.slot() == RoundPlan.Slot.SPECIAL ? "422-05" : "422-14";
    }

    @ExceptionHandler(RoundPlanConflictException.class)
    ProblemDetail handlePlanConflict(RoundPlanConflictException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-11");
    }

    @ExceptionHandler(ActionRoundClosedException.class)
    ProblemDetail handleRoundClosed(ActionRoundClosedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-01");
    }

    @ExceptionHandler(DuplicateSubmissionException.class)
    ProblemDetail handleDuplicateSubmission(DuplicateSubmissionException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-02");
    }

    @ExceptionHandler(ParadoxResolutionPhaseNotOpenException.class)
    ProblemDetail handleParadoxResolutionPhaseNotOpen(ParadoxResolutionPhaseNotOpenException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-06");
    }

    @ExceptionHandler(DuplicateParadoxResolutionSubmissionException.class)
    ProblemDetail handleDuplicateParadoxResolutionSubmission(DuplicateParadoxResolutionSubmissionException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-07");
    }

    @ExceptionHandler(DeclarationWindowClosedException.class)
    ProblemDetail handleDeclarationWindowClosed(DeclarationWindowClosedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-03");
    }

    @ExceptionHandler(ActivistDeclarationAlreadyRecordedException.class)
    ProblemDetail handleDeclarationAlreadyRecorded(ActivistDeclarationAlreadyRecordedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-04");
    }

    @ExceptionHandler(CardNotInHandException.class)
    ProblemDetail handleCardNotInHand(CardNotInHandException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-01");
    }

    @ExceptionHandler(JammedPlayerException.class)
    ProblemDetail handleJammedPlayer(JammedPlayerException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-02");
    }

    @ExceptionHandler(InvalidActionTargetException.class)
    ProblemDetail handleInvalidTarget(InvalidActionTargetException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-03");
    }

    @ExceptionHandler(FactionRequiredException.class)
    ProblemDetail handleFactionRequired(FactionRequiredException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-04");
    }

    @ExceptionHandler(InvalidSpecialActionException.class)
    ProblemDetail handleInvalidSpecialAction(InvalidSpecialActionException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-05");
    }

    @ExceptionHandler(DeclarationSpecialActionRequiredException.class)
    ProblemDetail handleDeclarationSpecialAction(DeclarationSpecialActionRequiredException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-07");
    }

    @ExceptionHandler(MomentumNotEligibleException.class)
    ProblemDetail handleMomentumNotEligible(MomentumNotEligibleException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-08");
    }

    @ExceptionHandler(ExposeAlreadyRecordedException.class)
    ProblemDetail handleExposeAlreadyRecorded(ExposeAlreadyRecordedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-05");
    }

    @ExceptionHandler({ExposeUnavailableException.class, ExposeTargetNotEligibleException.class})
    ProblemDetail handleExposeValidation(RuntimeException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-09");
    }

    @ExceptionHandler(UnknownActionTargetException.class)
    ProblemDetail handleUnknownActionTarget(UnknownActionTargetException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-06");
    }

    @ExceptionHandler({CardNotEligibleForActionRoundException.class, CardNotEligibleForParadoxResolutionException.class
    })
    ProblemDetail handleCardNotEligibleForPlayWindow(RuntimeException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-10");
    }

    @ExceptionHandler(HandSelectionNotOpenException.class)
    ProblemDetail handleHandSelectionNotOpen(HandSelectionNotOpenException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-08");
    }

    @ExceptionHandler(HandSelectionAlreadyResolvedException.class)
    ProblemDetail handleHandSelectionResolved(HandSelectionAlreadyResolvedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), "409-09");
    }

    @ExceptionHandler(InvalidHandSelectionException.class)
    ProblemDetail handleInvalidHandSelection(InvalidHandSelectionException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-11");
    }

    @ExceptionHandler({
        CardNotEligibleForRoundException.class,
        SpecialActionNotEligibleForEraException.class,
        SpecialActionNotEligibleForRoundException.class
    })
    ProblemDetail handleNotEligibleForRound(RuntimeException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-12");
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentNotValidException.class})
    ProblemDetail handleInvalidActionDocument() {
        return ProblemDetails.of(HttpStatus.BAD_REQUEST, "Invalid action request", "400-01");
    }

    @ExceptionHandler(InvalidParadoxResolutionRequestException.class)
    ProblemDetail handleInvalidParadoxResolutionRequest(InvalidParadoxResolutionRequestException ex) {
        return ProblemDetails.of(HttpStatus.BAD_REQUEST, ex.getMessage(), "400-01");
    }

    @ExceptionHandler(ParadoxResolutionTargetNotAffectedException.class)
    ProblemDetail handleParadoxResolutionTargetNotAffected(ParadoxResolutionTargetNotAffectedException ex) {
        return ProblemDetails.of(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), "422-13");
    }

    @ExceptionHandler(SpecialActionEraBudgetExhaustedException.class)
    ProblemDetail handleSpecialActionEraBudgetExhausted(SpecialActionEraBudgetExhaustedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), EXHAUSTED);
    }

    @ExceptionHandler(SealGameBudgetExhaustedException.class)
    ProblemDetail handleSealGameBudgetExhausted(SealGameBudgetExhaustedException ex) {
        return ProblemDetails.of(HttpStatus.CONFLICT, ex.getMessage(), EXHAUSTED);
    }
}
