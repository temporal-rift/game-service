package io.github.temporalrift.game.session.domain.event;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.session.domain.event.EraResolutionCompleted.Evaluation;
import io.github.temporalrift.game.session.domain.event.EraResolutionCompleted.TerminalResolution;
import io.github.temporalrift.game.session.domain.event.EraResolutionCompleted.TerminalState;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;

class ObjectiveResolutionTest {
    private final UUID game = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final List<UUID> seats = List.of(player, other);
    private final UUID event = UUID.randomUUID();
    private final UUID deferred = UUID.randomUUID();
    private final UUID winner = UUID.randomUUID();
    private final UUID target = UUID.randomUUID();
    private final Evaluation qualified = new Evaluation(player, event, target, true, "QUALIFIED");
    private final TerminalResolution applied = new TerminalResolution(event, 0, TerminalState.OUTCOME_APPLIED, winner);
    private final TerminalResolution stalled = new TerminalResolution(deferred, 1, TerminalState.STALLED, null);
    private final List<TerminalResolution> results = List.of(applied, stalled);
    private final ObjectiveState state = new ObjectiveState(
            1,
            List.of(
                    new ObjectiveState.Draw(event, game, true, List.of(target, winner)),
                    new ObjectiveState.Draw(deferred, game, false, List.of(other))),
            List.of(new ObjectiveState.Opening(event, List.of()), new ObjectiveState.Opening(deferred, List.of())),
            Map.of(),
            Set.of());

    @Test
    void creditsOnlyCleanEventsRegardlessOfDrawWinner() {
        var provisional = new Evaluation(other, deferred, null, true, "QUALIFIED");
        var barrier = new EraResolutionCompleted(game, 1, results, List.of(qualified, provisional));
        assertThat(barrier.eligiblePlayers(state, seats)).containsExactly(player);
        var empty = new EraResolutionCompleted(game, 1, results, List.of());
        assertThat(empty.eligiblePlayers(state, seats)).isEmpty();
        var failed = new Evaluation(player, event, target, false, "NOT_LEADING");
        assertThat(new EraResolutionCompleted(game, 1, results, List.of(failed)).eligiblePlayers(state, seats))
                .isEmpty();
    }

    @Test
    void rejectsIncompleteOrInconsistentEvidence() {
        reject(results, null);
        reject(results, List.of(qualified, qualified));
        reject(results, List.of(new Evaluation(game, event, null, true, "QUALIFIED")));
        reject(results, List.of(new Evaluation(player, game, null, true, "QUALIFIED")));
        reject(results, List.of(new Evaluation(player, event, other, true, "QUALIFIED")));
        reject(results, List.of(new Evaluation(player, event, null, false, "QUALIFIED")));
        reject(results, List.of(new Evaluation(player, event, null, true, "BLOCKED")));
        reject(results, List.of(new Evaluation(player, event, null, false, "UNKNOWN")));
        reject(List.of(applied), List.of());
        reject(List.of(applied, applied), List.of());
        reject(List.of(stalled, applied), List.of());
        reject(List.of(new TerminalResolution(event, 0, TerminalState.OUTCOME_APPLIED, other), stalled), List.of());
        reject(List.of(applied, new TerminalResolution(deferred, 1, TerminalState.CASCADED, other)), List.of());
    }

    private void reject(List<TerminalResolution> terminals, List<Evaluation> evidence) {
        var barrier = new EraResolutionCompleted(game, 1, terminals, evidence);
        assertThatThrownBy(() -> barrier.eligiblePlayers(state, seats)).isInstanceOf(IllegalArgumentException.class);
    }
}
