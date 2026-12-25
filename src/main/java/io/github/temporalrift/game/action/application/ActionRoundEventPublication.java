package io.github.temporalrift.game.action.application;

import java.time.Clock;

import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.event.ActionEventPayload;
import io.github.temporalrift.game.action.domain.event.RoundPlanAccepted;
import io.github.temporalrift.game.action.domain.event.RoundResolutionRequested;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.shared.domain.event.ActionRoundClosed;
import io.github.temporalrift.game.shared.domain.event.ForesightDeclared;
import io.github.temporalrift.game.shared.domain.event.ForesightPrepared;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;

/** Publishes all events pulled from an action round through both delivery paths. */
public final class ActionRoundEventPublication {

    private ActionRoundEventPublication() {}

    /** Routes frozen input and closure externally. Only settlement can advance the session. */
    public static void publish(ActionRound round, ActionEventPublisher actionEventPublisher, Clock clock) {
        for (var payload : round.pullEvents()) {
            publishExternal(round, payload, actionEventPublisher, clock);
            if (!(payload instanceof RoundResolutionRequested || payload instanceof ActionRoundClosed)) {
                actionEventPublisher.publishInternally(payload);
            }
        }
    }

    private static void publishExternal(
            ActionRound round, Object payload, ActionEventPublisher publisher, Clock clock) {
        switch (payload) {
            case ActionEventPayload actionEvent ->
                publisher.publish(DomainEventEnvelope.create(
                        round.id(),
                        ActionRound.AGGREGATE_TYPE,
                        round.gameId(),
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        actionEvent,
                        clock));
            case ActionRoundClosed roundClosed ->
                publisher.publishRoundClosed(DomainEventEnvelope.create(
                        round.id(),
                        ActionRound.AGGREGATE_TYPE,
                        round.gameId(),
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        roundClosed,
                        clock));
            case RoundResolutionRequested frozen ->
                publisher.publishFrozenRound(DomainEventEnvelope.create(
                        round.id(),
                        ActionRound.AGGREGATE_TYPE,
                        round.gameId(),
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        frozen,
                        clock));
            case RoundPlanAccepted _, ForesightDeclared _, ForesightPrepared _ -> {
                // Internal facts are delivered only through the in-process path.
            }
            default -> throw new IllegalStateException("Unsupported action aggregate event: " + payload.getClass());
        }
    }
}
