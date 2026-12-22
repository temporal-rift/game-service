package io.github.temporalrift.game.session.application.listener;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import io.github.temporalrift.game.session.domain.port.out.ForesightRevealRepository;
import io.github.temporalrift.game.shared.domain.event.ForesightPrepared;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@Component
class PreparationProjection {
    private final ObjectiveStateRepository states;
    private final ForesightRevealRepository reveals;

    PreparationProjection(ObjectiveStateRepository states, ForesightRevealRepository reveals) {
        this.states = states;
        this.reveals = reveals;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    @Order(2)
    void prepared(ForesightPrepared event) {
        var state = states.lockState(event.gameId())
                .filter(s -> s.era() == event.eraNumber())
                .orElseThrow();
        var actor = state.actor(event.playerId());
        if (event.reservation() == null) {
            var reveal = reveals.findByGameIdAndEraNumberAndPlayerId(
                            event.gameId(), event.eraNumber(), event.playerId())
                    .orElseThrow();
            actor.preview().addAll(reveal.catalogEventIds());
        } else if (actor.reserved().isEmpty()
                && actor.preview().contains(event.reservation().catalogEventId())) {
            actor.reserved().add(event.reservation());
        }
        states.saveState(event.gameId(), state);
    }
}
