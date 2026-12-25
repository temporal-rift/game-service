package io.github.temporalrift.game.action.application.saga;

import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.domain.event.RoundPlanAccepted;
import io.github.temporalrift.game.shared.domain.event.StartActionRoundRequested;

@ExtendWith(MockitoExtension.class)
class ActionRoundSagaEventListenerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();
    static final int ERA_NUMBER = 1;
    static final int ROUND_NUMBER = 2;

    @Mock
    ActionRoundSaga saga;

    @Mock
    ActionRoundTimerScheduler timerScheduler;

    @Test
    @DisplayName("onStartActionRound delegates to saga and schedules timer after commit")
    void onStartActionRound_delegatesToSagaAndSchedulesTimer() {
        // given
        var listener = new ActionRoundSagaEventListener(saga, timerScheduler);
        var playerIds = List.of(PLAYER_ID, UUID.randomUUID());
        var activePlayerIds = List.of(PLAYER_ID);
        var event = new StartActionRoundRequested(GAME_ID, ERA_NUMBER, ROUND_NUMBER, playerIds, activePlayerIds);
        var result = new ActionRoundSaga.StartResult(UUID.randomUUID(), Instant.parse("2099-01-01T00:00:30Z"));
        given(saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, playerIds, activePlayerIds))
                .willReturn(result);

        // when
        listener.onStartActionRound(event);

        // then
        then(saga).should().start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, playerIds, activePlayerIds);
        then(timerScheduler).should().scheduleAfterCommit(result);
    }

    @Test
    void repeatedRoundDoesNotScheduleAnotherTimer() {
        var players = List.of(PLAYER_ID);
        given(saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, players, players))
                .willReturn(new ActionRoundSaga.StartResult(UUID.randomUUID(), Instant.EPOCH, false));
        new ActionRoundSagaEventListener(saga, timerScheduler)
                .onStartActionRound(new StartActionRoundRequested(GAME_ID, ERA_NUMBER, ROUND_NUMBER, players, players));
        then(timerScheduler).shouldHaveNoInteractions();
    }

    @Test
    void acceptedPlanAdvancesTheSubmittingPlayer() {
        var listener = new ActionRoundSagaEventListener(saga, timerScheduler);
        listener.onRoundPlanAccepted(new RoundPlanAccepted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_ID));
        then(saga).should().handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_ID);
    }
}
