package io.github.temporalrift.game.action.domain.actionround;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.event.ForesightDeclared;
import io.github.temporalrift.game.shared.domain.event.ForesightPrepared;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

class TwoSlotActionRoundTest {
    private static final Instant DEADLINE = Instant.parse("2026-01-01T00:01:00Z");
    private static final Instant BEFORE = DEADLINE.minusSeconds(1);
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID C = UUID.randomUUID();
    private static final UUID EVENT = UUID.randomUUID();
    private static final UUID OUTCOME = UUID.randomUUID();
    private static final UUID GAME = UUID.randomUUID();

    private static ActionRound round(List<SubmittedAction> declarations) {
        return new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(GAME, 1, 1, 60, ActionMode.TWO_SLOT, DEADLINE),
                new ActionRoundParticipants(List.of(A, B, C), declarations));
    }

    @Test
    void anAcceptedReceiptSurvivesClosureAndRejectsChangedContent() {
        var round = round(List.of());
        var plan = new RoundPlan(UUID.randomUUID(), A, null, null);
        round.acceptPlan(plan, null, null, BEFORE);
        round.close("TIMER_EXPIRED");
        assertThat(round.isAcceptedReplay(plan, DEADLINE)).isTrue();
        var changed = new RoundPlan(
                plan.planId(), A, null, new RoundPlan.Special(SpecialAction.REWEAVE, EVENT, OUTCOME, null));
        assertThatThrownBy(() -> round.isAcceptedReplay(changed, DEADLINE))
                .isInstanceOf(RoundPlanConflictException.class);
        var late = new RoundPlan(UUID.randomUUID(), B, null, null);
        assertThatThrownBy(() -> round.isAcceptedReplay(late, DEADLINE)).isInstanceOf(RoundPlanConflictException.class);
    }

    @Test
    void expiryLeavesTheDeclarationInTheFrozenSpecialSlot() {
        var declaration = new SubmittedAction.SpecialActionSubmission(
                A, Faction.ACTIVISTS, SpecialAction.RALLY, null, null, EVENT, OUTCOME, null);
        var round = round(List.of(declaration));
        assertThat(round.pendingPlayerIds()).contains(A);
        var late = new RoundPlan(UUID.randomUUID(), A, null, null);
        assertThatThrownBy(() -> round.isAcceptedReplay(late, DEADLINE)).isInstanceOf(RoundPlanConflictException.class);
        round.close("TIMER_EXPIRED");
        assertThat(round.liveActions()).containsExactly(declaration);
        assertThat(RoundPlanSnapshot.fromRound(round, A).declaration().mode()).isEqualTo(SpecialAction.RALLY);
        assertThat(RoundPlanSnapshot.fromRound(round, A).planId()).isNull();
    }

    @Test
    void mutualNullifyAndGradeTwoCancellationUseTheFrozenSlots() {
        var rally = new SubmittedAction.SpecialActionSubmission(
                B, Faction.ACTIVISTS, SpecialAction.RALLY, null, null, EVENT, OUTCOME, null);
        var round = round(List.of(rally));
        var aTargets = List.of(
                new RoundPlan.SlotTarget(B, RoundPlan.Slot.CARD), new RoundPlan.SlotTarget(C, RoundPlan.Slot.SPECIAL));
        var bTargets = List.of(new RoundPlan.SlotTarget(A, RoundPlan.Slot.CARD));
        acceptNullify(round, A, CardGrade.II, aTargets);
        acceptNullify(round, B, CardGrade.I, bTargets);
        round.close("TIMER_EXPIRED");
        assertThat(round.cancelledSlots())
                .containsExactlyInAnyOrder(
                        new RoundPlan.SlotTarget(A, RoundPlan.Slot.CARD),
                        new RoundPlan.SlotTarget(B, RoundPlan.Slot.CARD));
        assertThat(round.liveActions()).containsExactly(rally);
    }

    @Test
    void gradeTwoNullifyCancelsOnlyTheNamedSpecialWhileTheFixedCardRemainsLive() {
        var round = round(List.of());
        var pushId = UUID.randomUUID();
        var pushChoice = new RoundPlan.Card(pushId, EVENT, null, null, OUTCOME, null, null, null);
        var reweaveChoice = new RoundPlan.Special(SpecialAction.REWEAVE, EVENT, OUTCOME, null);
        var push = new SubmittedAction.CardAction(
                C, pushId, CardType.PUSH, CardGrade.I, EVENT, null, null, OUTCOME, null, null, null);
        var reweave = new SubmittedAction.SpecialActionSubmission(
                C, Faction.WEAVERS, SpecialAction.REWEAVE, null, null, EVENT, OUTCOME, null);
        round.acceptPlan(new RoundPlan(UUID.randomUUID(), C, pushChoice, reweaveChoice), push, reweave, BEFORE);
        acceptNullify(
                round,
                A,
                CardGrade.II,
                List.of(
                        new RoundPlan.SlotTarget(B, RoundPlan.Slot.CARD),
                        new RoundPlan.SlotTarget(C, RoundPlan.Slot.SPECIAL)));
        round.close("TIMER_EXPIRED");
        assertThat(round.cancelledSlots()).containsExactly(new RoundPlan.SlotTarget(C, RoundPlan.Slot.SPECIAL));
        assertThat(round.liveActions()).contains(push).doesNotContain(reweave);
        assertThat(RoundPlanSnapshot.fromRound(round, C).card().targetEventId()).isEqualTo(EVENT);
    }

    @Test
    void onlyUncancelledPreviewProducesPreparationAndNeitherWrites() {
        var round = round(List.of());
        for (var player : List.of(B, C)) {
            var choice = new RoundPlan.Special(
                    SpecialAction.FORESIGHT, null, null, null, RoundPlan.ForesightMode.PREVIEW_ONLY, null);
            var special = new SubmittedAction.SpecialActionSubmission(
                    player, Faction.PROPHETS, SpecialAction.FORESIGHT, null, null, null, null, null);
            round.acceptPlan(new RoundPlan(UUID.randomUUID(), player, null, choice), null, special, BEFORE);
        }
        acceptNullify(round, A, CardGrade.I, List.of(new RoundPlan.SlotTarget(B, RoundPlan.Slot.SPECIAL)));
        round.close("ALL_SUBMITTED");
        var facts = round.pullEvents();
        assertThat(facts.stream().filter(ForesightPrepared.class::isInstance))
                .containsExactly(new ForesightPrepared(GAME, 1, C, null));
        assertThat(facts.stream().filter(ForesightDeclared.class::isInstance)).isEmpty();
    }

    private static void acceptNullify(
            ActionRound round, UUID player, CardGrade grade, List<RoundPlan.SlotTarget> targets) {
        var id = UUID.randomUUID();
        var choice = new RoundPlan.Card(id, null, null, null, null, null, targets, null);
        var card = new SubmittedAction.CardAction(
                player,
                id,
                CardType.NULLIFY,
                grade,
                null,
                null,
                null,
                null,
                null,
                targets.stream().map(RoundPlan.SlotTarget::playerId).toList(),
                null);
        round.acceptPlan(new RoundPlan(UUID.randomUUID(), player, choice, null), card, null, BEFORE);
    }
}
