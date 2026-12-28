package io.github.temporalrift.game.shared.application;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@Component
class ObjectiveDrawProjection {
    private final ObjectiveStateRepository states;

    ObjectiveDrawProjection(ObjectiveStateRepository states) {
        this.states = states;
    }

    @EventListener
    void banked(EraScored scored) {
        var event = scored.snapshot();
        states.lockState(event.gameId())
                .filter(state -> state.era() == event.eraNumber())
                .ifPresent(state -> {
                    event.marks().stream()
                            .filter(mark -> mark.delta() == 1)
                            .forEach(
                                    mark -> state.actor(mark.playerId()).marks().add(event.eraNumber()));
                    states.saveState(event.gameId(), state);
                });
    }

    @EventListener
    void drawn(EventsDrawn draw) {
        states.lockState(draw.gameId())
                .filter(state -> state.era() < draw.eraNumber())
                .ifPresent(state -> states.saveState(draw.gameId(), state.next(draw)));
    }
}
