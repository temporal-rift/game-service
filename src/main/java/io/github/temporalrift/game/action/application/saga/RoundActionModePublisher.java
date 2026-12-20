package io.github.temporalrift.game.action.application.saga;

import java.time.Clock;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.action.domain.event.RoundActionModeSelected;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;

@Component
class RoundActionModePublisher {
    private final ActionEventPublisher events;
    private final Clock clock;

    RoundActionModePublisher(ActionEventPublisher events, Clock clock) {
        this.events = events;
        this.clock = clock;
    }

    @ApplicationModuleListener
    void onGameStarted(GameStarted event) {
        events.publish(DomainEventEnvelope.create(
                event.gameId(),
                "Game",
                event.gameId(),
                DomainEventEnvelope.SCHEMA_VERSION_V1,
                new RoundActionModeSelected(event.gameId(), event.actionMode()),
                clock));
    }
}
