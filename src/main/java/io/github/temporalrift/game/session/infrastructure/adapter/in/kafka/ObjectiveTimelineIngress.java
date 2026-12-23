package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraOpeningPublishedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ForesightReservationChangedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ForesightWritingStateChangedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.SpecialRejectedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.Status;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.WeaverConnectionStatePublishedPayload;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.shared.domain.event.ErasureRefund;
import io.github.temporalrift.game.shared.domain.event.OpeningReady;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState.Target;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.MessagePayloads;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.TimelineEventEnvelope;

/** Process in partition order before forwarding settlement to the next round. */
@Component
class ObjectiveTimelineIngress {
    private static final String OPEN = "EraOpeningPublished";
    private static final String RESERVATION = "ForesightReservationChanged";
    private static final String WRITING = "ForesightWritingStateChanged";
    private static final String LINKS = "WeaverConnectionStatePublished";
    private static final String REJECTION = "SpecialRejected";
    private static final Set<String> TYPES = Set.of(OPEN, RESERVATION, WRITING, LINKS, REJECTION);
    private final ProcessedEventRepository claims;
    private final ObjectiveStateRepository states;
    private final ObjectMapper json;
    private final ApplicationEventPublisher events;
    private final SessionGameRulesPort rules;

    ObjectiveTimelineIngress(
            ProcessedEventRepository claims,
            ObjectiveStateRepository states,
            ObjectMapper json,
            ApplicationEventPublisher events,
            SessionGameRulesPort rules) {
        this.claims = claims;
        this.states = states;
        this.json = json;
        this.events = events;
        this.rules = rules;
    }

    void accept(TimelineEventEnvelope header, Message<Object> message) {
        var type = header.eventType();
        if (type == null
                || header.gameId() == null
                || !TYPES.contains(type)
                || !new TimelineEventClaim(claims, type, "session.objective-state").tryClaim(header, message)) {
            return;
        }
        states.lockState(header.gameId()).ifPresent(state -> {
            switch (type) {
                case OPEN ->
                    opening(header, state, MessagePayloads.read(json, message, EraOpeningPublishedPayload.class));
                case RESERVATION ->
                    reservation(
                            header,
                            state,
                            MessagePayloads.read(json, message, ForesightReservationChangedPayload.class));
                case WRITING ->
                    writing(
                            header,
                            state,
                            MessagePayloads.read(json, message, ForesightWritingStateChangedPayload.class));
                case LINKS ->
                    links(
                            header,
                            state,
                            MessagePayloads.read(json, message, WeaverConnectionStatePublishedPayload.class));
                case REJECTION ->
                    rejection(header, state, MessagePayloads.read(json, message, SpecialRejectedPayload.class));
                default -> throw new IllegalStateException("Unexpected objective event");
            }
            if (state.releasePending()) {
                events.publishEvent(new OpeningReady(header.gameId(), state.era()));
            }
            states.saveState(header.gameId(), state);
        });
    }

    private void opening(TimelineEventEnvelope header, ObjectiveState state, EraOpeningPublishedPayload payload) {
        if (!header.matchesGameId(payload.gameId())
                || payload.eraNumber() != state.era()
                || payload.events() == null
                || payload.events().stream().anyMatch(e -> e == null || e.outcomes() == null)) {
            return;
        }
        var snapshot = payload.events().stream()
                .map(e -> new ObjectiveState.Opening(
                        e.eventId(),
                        e.outcomes().stream()
                                .map(o -> new ObjectiveState.Branch(o.outcomeId(), o.weight(), o.eligible()))
                                .toList()))
                .toList();
        if (state.accept(snapshot, rules.probabilityBounds().ceiling())) {
            events.publishEvent(new OpeningReady(payload.gameId(), state.era()));
        }
    }

    private void reservation(TimelineEventEnvelope header, ObjectiveState state, ForesightReservationChangedPayload p) {
        if (!header.matchesGameId(p.gameId())
                || p.playerId() == null
                || p.reservedEra() != state.era()
                || p.status() == null
                || p.catalogEventId() == null
                || p.eraNumber() != state.era()) {
            return;
        }
        var coordinate = new ObjectiveState.Reservation(p.catalogEventId(), p.outcomeIndex());
        if (p.status() == Status.ACTIVATED) {
            state.resolve(p.playerId(), coordinate, new Target(p.boundEventId(), p.boundOutcomeId()));
        } else if (p.status() == Status.EXPIRED && p.boundEventId() == null && p.boundOutcomeId() == null) {
            state.resolve(p.playerId(), coordinate, null);
        }
    }

    private void writing(TimelineEventEnvelope header, ObjectiveState state, ForesightWritingStateChangedPayload p) {
        if (!header.matchesGameId(p.gameId())
                || p.eraNumber() != state.era()
                || p.playerId() == null
                || p.state() == null) {
            return;
        }
        var target = new Target(p.eventId(), p.outcomeId());
        switch (p.state()) {
            case ACTIVE -> state.writing(p.playerId(), target, false);
            case VOIDED -> state.writing(p.playerId(), target, true);
            default -> {
                /* Unknown future states grant no entitlement. */
            }
        }
    }

    private void links(TimelineEventEnvelope header, ObjectiveState state, WeaverConnectionStatePublishedPayload p) {
        if (!header.matchesGameId(p.gameId())
                || p.eraNumber() != state.era()
                || p.playerId() == null
                || header.occurredAt() == null
                || p.activeLinks() == null
                || p.confirmedHistory() == null) {
            return;
        }
        var confirmed =
                p.confirmedHistory().stream().map(link -> link.eventId()).collect(Collectors.toSet());
        var pending = p.pendingLink() == null
                ? null
                : new Target(p.pendingLink().eventId(), p.pendingLink().outcomeId());
        var links = new ObjectiveState.Links(
                header.occurredAt(), p.activeLinks().size(), confirmed, pending, p.connectionRevision());
        state.actor(p.playerId()).connection(links);
    }

    private void rejection(TimelineEventEnvelope header, ObjectiveState state, SpecialRejectedPayload p) {
        if (header.matchesGameId(p.gameId())
                && state.era() == p.eraNumber()
                && p.playerId() != null
                && p.specialAction() != null
                && "ANNIHILATE".equals(p.specialAction().name())
                && "ERASURE_OUT_OF_BOUNDS".equals(p.reason())) {
            events.publishEvent(
                    new ErasureRefund(p.gameId(), p.eraNumber(), p.playerId(), p.targetEventId(), p.targetOutcomeId()));
        }
    }
}
