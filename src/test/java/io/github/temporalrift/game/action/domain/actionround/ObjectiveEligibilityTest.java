package io.github.temporalrift.game.action.domain.actionround;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import io.github.temporalrift.game.action.domain.actionround.RoundPlan.ForesightMode;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraBudgetExhaustedException;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState.Target;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

class ObjectiveEligibilityTest {
    private final UUID game = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID catalog = UUID.randomUUID();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID c = UUID.randomUUID();

    private EventsDrawn draw(int era) {
        return new EventsDrawn(
                game,
                era,
                List.of(new EventsDrawn.FutureEvent(
                        event,
                        "Example",
                        List.of(
                                new EventsDrawn.Outcome(a, "First", 50, 0),
                                new EventsDrawn.Outcome(b, "Second", 30, 1),
                                new EventsDrawn.Outcome(c, "Third", 20, 2)),
                        CarryOverState.FRESH,
                        catalog,
                        null,
                        List.of())));
    }

    private List<ObjectiveState.Opening> opening(int first, int second, int third) {
        return List.of(new ObjectiveState.Opening(
                event,
                List.of(
                        new ObjectiveState.Branch(a, first, first != 0),
                        new ObjectiveState.Branch(b, second, true),
                        new ObjectiveState.Branch(c, third, true))));
    }

    private RoundPlan.Special rewrite(UUID outcome) {
        return new RoundPlan.Special(SpecialAction.REWRITE, event, outcome, null);
    }

    private RoundPlan.Special write() {
        return new RoundPlan.Special(SpecialAction.FORESIGHT, event, c, null, ForesightMode.WRITE, null);
    }

    @Test
    void onlyCompleteMatchingOpeningReleasesDecisions() {
        var state = new ObjectiveState().next(draw(1));
        var policy = new ObjectiveEligibility(state, player, 1);
        assertThatThrownBy(() -> policy.requireOpening(1)).isInstanceOf(RoundPlanConflictException.class);
        assertThat(state.accept(List.of(), 90)).isFalse();
        assertThat(state.accept(opening(0, 65, 34), 90)).isFalse();
        assertThat(state.accept(opening(0, 65, 35), 90)).isTrue();
        assertThat(state.accept(opening(50, 30, 20), 90)).isFalse();
        policy.requireOpening(1);
        assertThat(state.weight(event, b)).isEqualTo(65);
        var erased = rewrite(a);
        assertThatThrownBy(() -> policy.validate(erased)).isInstanceOf(InvalidActionTargetException.class);
        var leader = rewrite(b);
        assertThatThrownBy(() -> policy.validate(leader)).isInstanceOf(InvalidActionTargetException.class);
        policy.validate(rewrite(c));
    }

    @Test
    void tiedLeadersCannotBeRewritten() {
        var state = new ObjectiveState().next(draw(2));
        state.accept(opening(42, 42, 16), 90);
        var policy = new ObjectiveEligibility(state, player, 2);
        for (var id : List.of(a, b)) {
            var attempt = rewrite(id);
            assertThatThrownBy(() -> policy.validate(attempt)).isInstanceOf(InvalidActionTargetException.class);
        }
        policy.validate(rewrite(c));
    }

    @Test
    void reservationRequiresOwnPreviewAndIndependentAllowance() {
        var state = new ObjectiveState().next(draw(1));
        state.accept(opening(40, 40, 20), 90);
        var policy = new ObjectiveEligibility(state, player, 1);
        var choice =
                new RoundPlan.Special(SpecialAction.FORESIGHT, event, c, null, ForesightMode.WRITE_AND_PREVIEW, null);
        policy.validate(choice);
        policy.commit(choice);
        var second = new ObjectiveEligibility(state, player, 2);
        var reserve = new RoundPlan.Special(
                SpecialAction.FORESIGHT,
                null,
                null,
                null,
                ForesightMode.RESERVE,
                new RoundPlan.Reservation(catalog, 1));
        state.actor(UUID.randomUUID()).preview().add(catalog);
        assertThatThrownBy(() -> second.validate(reserve)).isInstanceOf(InvalidActionTargetException.class);
        var attempt = write();
        assertThatThrownBy(() -> second.validate(attempt)).isInstanceOf(SpecialActionEraBudgetExhaustedException.class);
        state.actor(player).preview().add(catalog);
        assertThat(second.modes()).containsExactly(ForesightMode.RESERVE);
        second.validate(reserve);
        assertThat(state.actor(player).reserved()).isEmpty();
    }

    @Test
    void activationAndWritingPrecedeBarrierAndVoidIsTerminal() {
        var previous = new ObjectiveState().next(draw(1));
        var coordinate = new ObjectiveState.Reservation(catalog, 1);
        previous.actor(player).reserved().add(coordinate);
        var state = previous.next(draw(2));
        var target = new Target(event, b);
        state.resolve(player, coordinate, new Target(event, a));
        assertThat(state.accept(opening(40, 40, 20), 90)).isFalse();
        state.resolve(player, coordinate, target);
        assertThat(state.accept(opening(40, 40, 20), 90)).isFalse();
        var actor = state.actor(player);
        actor.writing(target, false);
        assertThat(state.accept(opening(40, 40, 20), 90)).isTrue();
        var policy = new ObjectiveEligibility(state, player, 1);
        assertThat(policy.modes()).containsExactly(ForesightMode.PREVIEW_ONLY);
        var fulfillment = new RoundPlan.Special(SpecialAction.FULFILLMENT, event, null, null);
        policy.validate(fulfillment);
        actor.writing(target, true);
        actor.writing(target, false);
        assertThatThrownBy(() -> policy.validate(fulfillment)).isInstanceOf(InvalidActionTargetException.class);
        var attempt = write();
        assertThatThrownBy(() -> policy.validate(attempt)).isInstanceOf(SpecialActionEraBudgetExhaustedException.class);
    }

    @Test
    void expiredReservationLeavesWritingAvailable() {
        var previous = new ObjectiveState().next(draw(4));
        var coordinate = new ObjectiveState.Reservation(UUID.randomUUID(), 1);
        previous.actor(player).reserved().add(coordinate);
        var state = previous.next(draw(5));
        state.resolve(player, coordinate, null);
        assertThat(state.accept(opening(40, 40, 20), 90)).isTrue();
        var policy = new ObjectiveEligibility(state, player, 1);
        assertThat(policy.modes()).containsExactly(ForesightMode.WRITE);
        policy.validate(write());
        assertThat(policy.outsideWindow(SpecialAction.CASCADE)).isTrue();
    }

    @Test
    void tapestryRequiresActiveLineageAndPendingTarget() {
        var state = new ObjectiveState().next(draw(1));
        var policy = new ObjectiveEligibility(state, player, 1);
        var actor = state.actor(player);
        var target = new Target(event, b);
        actor.connection(new ObjectiveState.Links(Instant.EPOCH, 1, Set.of(a, c), target));
        assertThat(policy.linkEligible(SpecialAction.TAPESTRY, null)).isFalse();
        actor.connection(new ObjectiveState.Links(Instant.EPOCH.plusSeconds(2), 2, Set.of(a, c), target));
        actor.connection(new ObjectiveState.Links(Instant.EPOCH.plusSeconds(1), 1, Set.of(a, c), null));
        assertThat(policy.linkEligible(SpecialAction.TAPESTRY, null)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(
            value = SpecialAction.class,
            names = {"THREAD", "REWEAVE", "REWRITE", "FULFILLMENT", "ANNIHILATE", "FORESIGHT"})
    void closedByRoundThree(SpecialAction action) {
        var policy = new ObjectiveEligibility(new ObjectiveState().next(draw(1)), player, 3);
        var choice = new RoundPlan.Special(action, event, c, null);
        assertThatThrownBy(() -> policy.validate(choice)).isInstanceOf(SpecialActionNotEligibleForRoundException.class);
    }
}
