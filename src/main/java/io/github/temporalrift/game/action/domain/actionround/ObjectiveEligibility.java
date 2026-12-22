package io.github.temporalrift.game.action.domain.actionround;

import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.action.domain.actionround.RoundPlan.ForesightMode;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraBudgetExhaustedException;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

/** Evaluates public opening facts and only the submitting actor's private entitlements. */
public record ObjectiveEligibility(ObjectiveState state, UUID player, int round) {
    public void requireOpening(int era) {
        if (state.era() != era || !state.ready()) {
            throw new RoundPlanConflictException("The opening is not available");
        }
    }

    public void validateCard(SubmittedAction.CardAction card) {
        if (card.cardType() == CardType.STALL && (round > 2 || finalEra())) {
            throw new CardNotEligibleForRoundException(card.cardType(), state.era(), round);
        }
        requireLive(card.targetEventId(), card.targetOutcomeId());
        requireLive(card.targetEventId(), card.sourceOutcomeId());
    }

    private void requireLive(UUID event, UUID outcome) {
        if (outcome != null && state.weight(event, outcome) < 0) {
            throw invalid();
        }
    }

    private boolean finalEra() {
        return state.era() >= ObjectiveMarkRules.FIVE_ERAS.maxEras();
    }

    public boolean outsideWindow(SpecialAction action) {
        return switch (action) {
            case ANNIHILATE -> round != 2;
            case THREAD, REWEAVE, REWRITE, FULFILLMENT, FORESIGHT -> round > 2;
            case CASCADE -> finalEra();
            default -> false;
        };
    }

    public List<ForesightMode> modes() {
        var actor = state.actor(player);
        return Arrays.stream(ForesightMode.values())
                .filter(this::inWindow)
                .filter(mode -> !mode.writes() || !actor.written())
                .filter(mode -> mode != ForesightMode.RESERVE
                        || (!actor.preview().isEmpty() && actor.reserved().isEmpty()))
                .toList();
    }

    private boolean inWindow(ForesightMode mode) {
        return switch (mode) {
            case WRITE -> round <= 2;
            case WRITE_AND_PREVIEW, PREVIEW_ONLY -> round == 1 && !finalEra();
            case RESERVE -> round == 2 && !finalEra();
        };
    }

    public void validate(RoundPlan.Special choice) {
        var action = choice.specialAction();
        if (outsideWindow(action)) {
            throw timing(action);
        }
        if (action == SpecialAction.FORESIGHT) {
            validateForesight(choice);
            return;
        }
        if (choice.foresightMode() != null || choice.reservation() != null || !validShape(choice)) {
            throw shape();
        }
        if (action != SpecialAction.CASCADE) {
            requireLive(choice.targetEventId(), choice.targetOutcomeId());
        }
        if (action == SpecialAction.REWRITE && !state.trailing(choice.targetEventId(), choice.targetOutcomeId())) {
            throw invalid();
        }
        if (action == SpecialAction.FULFILLMENT && !state.actor(player).live(choice.targetEventId())) {
            throw invalid();
        }
        if (!linkEligible(action, choice.targetEventId())) {
            throw invalid();
        }
    }

    private static boolean validShape(RoundPlan.Special choice) {
        boolean event = choice.targetEventId() != null;
        boolean outcome = choice.targetOutcomeId() != null;
        boolean opponent = choice.targetPlayerId() != null;
        return switch (choice.specialAction()) {
            case CORRUPT, EXPOSE -> opponent && !event && !outcome;
            case OBSCURE, TAPESTRY -> !opponent && !event && !outcome;
            case FULFILLMENT -> !opponent && event && !outcome;
            case RALLY, MOMENTUM -> false;
            default -> !opponent && event && outcome;
        };
    }

    public boolean linkEligible(SpecialAction action, UUID event) {
        var links = state.actor(player).links();
        var link = links.isEmpty() ? null : links.getFirst();
        return switch (action) {
            case TAPESTRY -> link != null && link.active() >= 2 && link.pending() != null;
            case REWEAVE ->
                link != null
                        && link.pending() != null
                        && (event == null || !link.confirmed().contains(event));
            case THREAD ->
                link == null
                        || (link.pending() == null
                                && (event == null || !link.confirmed().contains(event)));
            default -> true;
        };
    }

    private void validateForesight(RoundPlan.Special choice) {
        var mode = choice.foresightMode();
        var reservation = choice.reservation();
        if (mode == null
                || choice.targetPlayerId() != null
                || mode.writes() != (choice.targetEventId() != null)
                || mode.writes() != (choice.targetOutcomeId() != null)
                || (mode == ForesightMode.RESERVE) != (reservation != null)) {
            throw shape();
        }
        if (!inWindow(mode)) {
            throw timing(SpecialAction.FORESIGHT);
        }
        var actor = state.actor(player);
        if ((mode.writes() && actor.written())
                || (reservation != null && !actor.reserved().isEmpty())) {
            throw new SpecialActionEraBudgetExhaustedException(player, SpecialAction.FORESIGHT, state.era());
        }
        if (reservation != null
                && (!actor.preview().contains(reservation.catalogEventId())
                        || reservation.outcomeIndex() < 0
                        || reservation.outcomeIndex() > 2)) {
            throw invalid();
        }
        requireLive(choice.targetEventId(), choice.targetOutcomeId());
    }

    public void commit(RoundPlan.Special choice) {
        if (choice.foresightMode() != null && choice.foresightMode().writes()) {
            state.actor(player)
                    .commitments()
                    .add(new ObjectiveState.Target(choice.targetEventId(), choice.targetOutcomeId()));
        }
    }

    private SpecialActionNotEligibleForRoundException timing(SpecialAction action) {
        return new SpecialActionNotEligibleForRoundException(action, state.era(), round);
    }

    private static RoundPlanValidationException shape() {
        return new RoundPlanValidationException(RoundPlan.Slot.SPECIAL, "Invalid special fields");
    }

    private static InvalidActionTargetException invalid() {
        return new InvalidActionTargetException("Invalid action target");
    }
}
