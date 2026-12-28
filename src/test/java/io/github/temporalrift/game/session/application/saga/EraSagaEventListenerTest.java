package io.github.temporalrift.game.session.application.saga;

import static org.mockito.BDDMockito.then;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;

@ExtendWith(MockitoExtension.class)
class EraSagaEventListenerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final List<UUID> PLAYER_IDS = List.of(PLAYER_1, PLAYER_2);

    @Mock
    EraSaga eraSaga;

    @Mock
    EraSagaAdvancer eraSagaAdvancer;

    @InjectMocks
    EraSagaEventListener listener;

    @Test
    @DisplayName("EraStarted — delegates to eraSaga.start with all fields from the event")
    void onEraStarted_delegatesToEraSagaStart() {
        // given
        var carryOver = new PendingCarryOverEvent(UUID.randomUUID(), CarryOverState.CASCADED);
        var event = new EraStarted(GAME_ID, 2, List.of(carryOver), PLAYER_IDS);

        // when
        listener.onEraStarted(event);

        // then
        then(eraSaga).should().start(GAME_ID, 2, PLAYER_IDS, List.of(carryOver));
    }

    @Test
    @DisplayName(
            "RoundResolutionSettledApplicationEvent — delegates to advancer.handleRoundSettled with gameId from event")
    void onRoundResolutionSettled_delegatesToAdvancer() {
        // given
        var event = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 2);

        // when
        listener.onRoundResolutionSettled(event);

        // then
        then(eraSagaAdvancer).should().handleRoundSettled(event);
    }

    @Test
    void bankedMarksDelegateToTheEraDecision() {
        var banked = new io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked(GAME_ID, 1, List.of());
        var event = new EraScored(banked, 1);
        listener.onMarksBanked(event);
        then(eraSagaAdvancer).should().handleMarksBanked(event);
    }

    @Test
    void onBandsPublished_delegatesCurrentEra() {
        listener.onBandsPublished(new BandsPublishedApplicationEvent(GAME_ID, 2));
        then(eraSagaAdvancer).should().handleBandsPublished(GAME_ID, 2);
    }

    @Test
    @DisplayName("ResolutionFailed — delegates matching game and era to the advancer")
    void onResolutionFailed_delegatesToAdvancerHandleResolutionFailed() {
        // given
        var event = new ResolutionFailedApplicationEvent(GAME_ID, 2, UUID.randomUUID(), "PROBABILITY_SUM_INVALID");

        // when
        listener.onResolutionFailed(event);

        // then
        then(eraSagaAdvancer).should().handleResolutionFailed(GAME_ID, 2);
    }
}
