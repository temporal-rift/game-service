package io.github.temporalrift.game.scoring.application.listener;

import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.application.command.EraPlacementCommandHandler;
import io.github.temporalrift.game.shared.domain.event.EraPlacementRequested;

/**
 * Places an era when the session asks. Runs in its own transaction after the session's request commits, so a failure
 * here leaves the request incomplete for resubmission and never undoes the session's progress.
 */
@Component
class EraPlacementEventListener {

    private final EraPlacementCommandHandler eraPlacement;

    EraPlacementEventListener(EraPlacementCommandHandler eraPlacement) {
        this.eraPlacement = eraPlacement;
    }

    @ApplicationModuleListener
    void onEraPlacementRequested(EraPlacementRequested event) {
        eraPlacement.place(event);
    }
}
