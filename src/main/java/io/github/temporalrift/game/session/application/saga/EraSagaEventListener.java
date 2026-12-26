package io.github.temporalrift.game.session.application.saga;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;

@Component
class EraSagaEventListener {

    private final EraSaga eraSaga;
    private final EraSagaAdvancer eraSagaAdvancer;

    EraSagaEventListener(EraSaga eraSaga, EraSagaAdvancer eraSagaAdvancer) {
        this.eraSaga = eraSaga;
        this.eraSagaAdvancer = eraSagaAdvancer;
    }

    @ApplicationModuleListener
    void onEraStarted(EraStarted event) {
        eraSaga.start(event.gameId(), event.eraNumber(), event.playerIds(), event.carryOverEvents());
    }

    @ApplicationModuleListener
    void onRoundResolutionSettled(RoundResolutionSettledApplicationEvent event) {
        eraSagaAdvancer.handleRoundSettled(event);
    }

    @ApplicationModuleListener
    void onMarksBanked(ObjectiveMarksBanked event) {
        eraSagaAdvancer.handleMarksBanked(event);
    }

    @ApplicationModuleListener
    void onBandsPublished(BandsPublishedApplicationEvent event) {
        eraSagaAdvancer.handleBandsPublished(event.gameId(), event.eraNumber());
    }

    @ApplicationModuleListener
    void onResolutionFailed(ResolutionFailedApplicationEvent event) {
        eraSagaAdvancer.handleResolutionFailed(event.gameId(), event.eraNumber());
    }
}
