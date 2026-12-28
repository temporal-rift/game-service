package io.github.temporalrift.game.shared.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

class ObjectiveDrawProjectionTest {
    @Test
    void projectsOnlyOwnImmediatelyPrecedingDeltaAcrossReplay() {
        var states = mock(ObjectiveStateRepository.class);
        var projection = new ObjectiveDrawProjection(states);
        var game = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var other = UUID.randomUUID();
        var first = new ObjectiveState().next(new EventsDrawn(game, 1, List.of()));
        when(states.lockState(game)).thenReturn(Optional.of(first));
        var snapshot = new ObjectiveMarksBanked(
                game,
                1,
                List.of(new ObjectiveMarksBanked.Mark(actor, 1, 1), new ObjectiveMarksBanked.Mark(other, 0, 1)));
        var scored = new EraScored(snapshot, 1);
        projection.banked(scored);
        projection.banked(scored);
        var second = first.next(new EventsDrawn(game, 2, List.of()));
        assertThat(second.momentum()).containsExactly(actor);
        when(states.lockState(game)).thenReturn(Optional.of(second));
        projection.banked(scored);
        var third = second.next(new EventsDrawn(game, 3, List.of()));
        assertThat(third.momentum()).isEmpty();
        assertThat(third.next(new EventsDrawn(game, 2, List.of()))).isSameAs(third);
    }
}
