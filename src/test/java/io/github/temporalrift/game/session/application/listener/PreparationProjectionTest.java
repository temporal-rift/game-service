package io.github.temporalrift.game.session.application.listener;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.session.domain.foresight.ForesightReveal;
import io.github.temporalrift.game.session.domain.port.out.ForesightRevealRepository;
import io.github.temporalrift.game.shared.domain.event.ForesightPrepared;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

class PreparationProjectionTest {
    @Test
    void deliveredPreviewIsPrivateAndOnlyFirstInspectedReservationBinds() {
        var states = mock(ObjectiveStateRepository.class);
        var reveals = mock(ForesightRevealRepository.class);
        var listener = new PreparationProjection(states, reveals);
        var game = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var other = UUID.randomUUID();
        var catalog = UUID.randomUUID();
        var state = new ObjectiveState(1, List.of(), new ArrayList<>(), new HashMap<>(), Set.of());
        var preview = new ForesightReveal(game, 1, actor, 2, List.of(catalog), null);
        when(states.lockState(game)).thenReturn(Optional.of(state));
        when(reveals.findByGameIdAndEraNumberAndPlayerId(game, 1, actor)).thenReturn(Optional.of(preview));
        listener.prepared(new ForesightPrepared(game, 1, actor, null));
        var coordinate = new ObjectiveState.Reservation(catalog, 1);
        listener.prepared(new ForesightPrepared(game, 1, other, coordinate));
        listener.prepared(new ForesightPrepared(game, 1, actor, coordinate));
        listener.prepared(new ForesightPrepared(game, 1, actor, new ObjectiveState.Reservation(catalog, 0)));
        assertThat(state.actor(other).preview()).isEmpty();
        assertThat(state.actor(other).reserved()).isEmpty();
        assertThat(state.actor(actor).reserved()).containsExactly(coordinate);
    }
}
