package io.github.temporalrift.game.action.application.saga;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.action.domain.event.RoundActionModeSelected;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

class RoundActionModePublisherTest {
    @Test
    void announcesTheStartedGameOnItsOwnPartition() {
        var events = mock(ActionEventPublisher.class);
        var publisher = new RoundActionModePublisher(events, Clock.systemUTC());
        var gameId = UUID.randomUUID();

        publisher.onGameStarted(
                new GameStarted(gameId, UUID.randomUUID(), List.of(), 3, 30, ObjectiveMarkRules.FIVE_ERAS));

        then(events)
                .should()
                .publish(argThat(event ->
                        event.gameId().equals(gameId) && event.payload().equals(new RoundActionModeSelected(gameId))));
    }
}
