package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.support.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.game.session.domain.futureevent.ProbabilityBounds;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.shared.domain.event.ErasureRefund;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.event.OpeningReady;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.TimelineEventEnvelope;

class ObjectiveTimelineIngressTest {
    private static final String GAME_ID = "gameId";
    private static final String ERA = "eraNumber";
    private static final String PLAYER = "playerId";
    private static final String EVENT = "eventId";
    private static final String OUTCOME = "outcomeId";
    private static final String OPEN = "EraOpeningPublished";
    private static final String WRITING = "ForesightWritingStateChanged";
    private static final String REJECTED = "SpecialRejected";
    private final UUID game = UUID.randomUUID();
    private final UUID catalog = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID c = UUID.randomUUID();
    private ObjectiveState state = new ObjectiveState(
            2,
            List.of(new ObjectiveState.Draw(event, catalog, true, List.of(a, b, c))),
            new ArrayList<>(),
            new HashMap<>(),
            Set.of());
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ProcessedEventRepository claims = mock(ProcessedEventRepository.class);
    private final ObjectiveStateRepository states = mock(ObjectiveStateRepository.class);
    private final SessionGameRulesPort rules = mock(SessionGameRulesPort.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final ObjectiveTimelineIngress ingress = new ObjectiveTimelineIngress(claims, states, json, events, rules);

    private void deliver(String type, Map<String, Object> payload) {
        var id = UUID.randomUUID();
        when(claims.tryMarkProcessed(id, "session.objective-state")).thenReturn(true, false);
        when(states.lockState(game)).thenReturn(Optional.of(state));
        var envelope = new TimelineEventEnvelope(id, type, game, "Game", game, Instant.EPOCH, 1);
        var message = MessageBuilder.<Object>withPayload(json.writeValueAsBytes(payload))
                .build();
        ingress.accept(envelope, message);
        ingress.accept(envelope, message);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ORW", "OWR", "ROW", "RWO", "WOR", "WRO"})
    void activationAndWritingMustMatchBeforeOpeningAndCannotReappearAfterLoss(String order) {
        when(rules.probabilityBounds()).thenReturn(new ProbabilityBounds(0, 90));
        state.actor(actor).awaiting().add(new ObjectiveState.Reservation(catalog, 1));
        var snapshot = openingSnapshot();
        for (char step : order.toCharArray()) {
            state = json.readValue(json.writeValueAsBytes(state), ObjectiveState.class);
            verifyNoInteractions(events);
            switch (step) {
                case 'O' -> deliver(OPEN, snapshot);
                case 'W' -> deliver(WRITING, writing("ACTIVE", 2));
                case 'R' ->
                    deliver(
                            "ForesightReservationChanged",
                            Map.of(
                                    GAME_ID,
                                    game,
                                    ERA,
                                    2,
                                    PLAYER,
                                    actor,
                                    "reservedEra",
                                    2,
                                    "catalogEventId",
                                    catalog,
                                    "outcomeIndex",
                                    1,
                                    "status",
                                    "ACTIVATED",
                                    "boundEventId",
                                    event,
                                    "boundOutcomeId",
                                    b));
                default -> throw new AssertionError(step);
            }
        }
        assertThat(state.actor(actor).written()).isTrue();
        verify(events).publishEvent(new OpeningReady(game, 2));
        deliver(OPEN, snapshot);
        verify(events).publishEvent(new OpeningReady(game, 2));
        assertThat(state.weight(event, b)).isEqualTo(65);
        deliver(WRITING, writing("VOIDED", 1));
        assertThat(state.actor(actor).live(event)).isTrue();
        deliver(WRITING, writing("VOIDED", 2));
        deliver(WRITING, writing("ACTIVE", 2));
        var restored = json.readValue(json.writeValueAsBytes(state), ObjectiveState.class);
        assertThat(restored.actor(actor).live(event)).isFalse();
        assertThat(restored.actor(actor).written()).isTrue();
    }

    private Map<String, Object> openingSnapshot() {
        var outcomes = List.of(
                Map.of(OUTCOME, a, "weight", 0, "eligible", false),
                Map.of(OUTCOME, b, "weight", 65, "eligible", true),
                Map.of(OUTCOME, c, "weight", 35, "eligible", true));
        return Map.of(GAME_ID, game, ERA, 2, "events", List.of(Map.of(EVENT, event, "outcomes", outcomes)));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void earlyVoidDominatesActiveAcrossRestart(boolean voidFirst) {
        var reservation = new ObjectiveState.Reservation(catalog, 1);
        state.actor(actor).awaiting().add(reservation);
        deliver(WRITING, writing(voidFirst ? "VOIDED" : "ACTIVE", 2));
        deliver(WRITING, writing(voidFirst ? "ACTIVE" : "VOIDED", 2));
        assertThat(state.actor(actor).written()).isFalse();
        assertThat(state.actor(actor).live(event)).isFalse();
        state = json.readValue(json.writeValueAsBytes(state), ObjectiveState.class);
        var target = new ObjectiveState.Target(event, b);
        state.resolve(actor, reservation, target);
        deliver(WRITING, writing("ACTIVE", 2));
        when(rules.probabilityBounds()).thenReturn(new ProbabilityBounds(0, 90));
        deliver(OPEN, openingSnapshot());
        deliver(OPEN, openingSnapshot());
        verify(events).publishEvent(new OpeningReady(game, 2));
        assertThat(state.actor(actor).voided()).containsExactly(target);
        assertThat(state.actor(actor).pendingWritings()).isEmpty();
        assertThat(state.actor(actor).live(event)).isFalse();
    }

    @Test
    void unrelatedWritingsCannotAuthorizeAnAwaitingActor() {
        var reservation = new ObjectiveState.Reservation(catalog, 1);
        state.actor(actor).awaiting().add(reservation);
        for (var field : List.of(GAME_ID, PLAYER, EVENT, OUTCOME)) {
            var payload = new HashMap<>(writing("ACTIVE", 2));
            payload.put(field, UUID.randomUUID());
            deliver(WRITING, payload);
        }
        deliver(WRITING, writing("ACTIVE", 1));
        assertThat(state.actors()).containsOnlyKeys(actor);
        assertThat(state.actor(actor).pendingWritings()).isEmpty();
        state.resolve(actor, reservation, new ObjectiveState.Target(event, b));
        assertThat(state.actor(actor).live(event)).isFalse();
    }

    @Test
    void pendingEvidenceIsPrivateToTheAwaitingActorAndExpiresAtTheNextDraw() {
        var reservation = new ObjectiveState.Reservation(catalog, 1);
        var other = UUID.randomUUID();
        state.actor(actor).awaiting().add(reservation);
        state.actor(other).awaiting().add(reservation);
        deliver(WRITING, writing("ACTIVE", 2));
        deliver(WRITING, writing("ACTIVE", 2));
        assertThat(state.actor(actor).pendingWritings()).hasSize(1);
        assertThat(state.actor(other).pendingWritings()).isEmpty();
        var next = state.next(new EventsDrawn(game, 3, List.of()));
        assertThat(next.actor(actor).pendingWritings()).isEmpty();
        var bound = new ObjectiveState.Target(event, b);
        state.resolve(other, reservation, bound);
        assertThat(state.actor(other).live(event)).isFalse();
        state.resolve(actor, reservation, bound);
        assertThat(state.actor(actor).live(event)).isTrue();
        state.writing(other, bound, false);
        assertThat(state.actor(other).live(event)).isTrue();
    }

    @Test
    void legacyActorHasNoPendingWriting() {
        var legacy = json.writeValueAsString(state.actor(actor)).replace(",\"pendingWritings\":[]", "");
        assertThat(legacy).doesNotContain("pendingWritings");
        assertThat(json.readValue(legacy, ObjectiveState.Actor.class).pendingWritings())
                .isEmpty();
    }

    @Test
    void expiryRequiresMatchingReservationAndNoBoundInstance() {
        var missing = UUID.randomUUID();
        var coordinate = new ObjectiveState.Reservation(missing, 1);
        state.actor(actor).awaiting().add(coordinate);
        var type = "ForesightReservationChanged";
        Map<String, Object> payload = new HashMap<>(Map.of(
                GAME_ID,
                game,
                ERA,
                2,
                PLAYER,
                actor,
                "reservedEra",
                2,
                "catalogEventId",
                missing,
                "outcomeIndex",
                1,
                "status",
                "EXPIRED"));
        payload.put("boundEventId", event);
        deliver(type, payload);
        payload.remove("boundEventId");
        payload.put("reservedEra", 3);
        deliver(type, payload);
        payload.put("reservedEra", 2);
        payload.put(ERA, 1);
        deliver(type, payload);
        payload.put(ERA, 2);
        payload.put(GAME_ID, UUID.randomUUID());
        deliver(type, payload);
        assertThat(state.actor(actor).awaiting()).containsExactly(coordinate);
        payload.put(GAME_ID, game);
        deliver(type, payload);
        assertThat(state.actor(actor).awaiting()).isEmpty();
        assertThat(state.actor(actor).written()).isFalse();
    }

    @Test
    void mismatchedGameAndStaleSnapshotsAreIgnored() {
        var wrong = UUID.randomUUID();
        var badWriting = new HashMap<>(writing("ACTIVE", 2));
        badWriting.put(GAME_ID, wrong);
        deliver(WRITING, badWriting);
        var badRejection = new HashMap<>(rejected("ANNIHILATE", "ERASURE_OUT_OF_BOUNDS"));
        badRejection.put(GAME_ID, wrong);
        deliver(REJECTED, badRejection);
        badRejection.put(GAME_ID, game);
        badRejection.put(ERA, 1);
        deliver(REJECTED, badRejection);
        deliver(OPEN, Map.of(GAME_ID, wrong, ERA, 2, "events", List.of()));
        deliver(OPEN, Map.of(GAME_ID, game, ERA, 1, "events", List.of()));
        deliver(
                "WeaverConnectionStatePublished",
                Map.of(
                        GAME_ID,
                        game,
                        ERA,
                        1,
                        PLAYER,
                        actor,
                        "confirmedHistory",
                        List.of(),
                        "activeLinks",
                        List.of(),
                        "successorThemes",
                        List.of(),
                        "openingMatchingEventIds",
                        List.of()));
        verifyNoInteractions(events);
        assertThat(state.actors()).isEmpty();
    }

    private Map<String, Object> writing(String status, int era) {
        return Map.of(GAME_ID, game, ERA, era, PLAYER, actor, EVENT, event, OUTCOME, b, "state", status);
    }

    @Test
    void onlyBoundsRejectionForAnnihilateCanRefund() {
        deliver(REJECTED, rejected("CASCADE", "ERASURE_OUT_OF_BOUNDS"));
        deliver(REJECTED, rejected("ANNIHILATE", "PROTECTED"));
        verifyNoInteractions(events);
        deliver(REJECTED, rejected("ANNIHILATE", "ERASURE_OUT_OF_BOUNDS"));
        verify(events).publishEvent(new ErasureRefund(game, 2, actor, event, b));
    }

    private Map<String, Object> rejected(String action, String reason) {
        return Map.of(
                GAME_ID,
                game,
                ERA,
                2,
                PLAYER,
                actor,
                "specialAction",
                action,
                "targetEventId",
                event,
                "targetOutcomeId",
                b,
                "reason",
                reason);
    }

    private Map<String, Object> emptyConnection() {
        var clear = new HashMap<String, Object>();
        clear.put(GAME_ID, game);
        clear.put(ERA, 2);
        clear.put(PLAYER, actor);
        clear.put("confirmedHistory", List.of());
        clear.put("activeLinks", List.of());
        clear.put("successorThemes", List.of());
        clear.put("openingMatchingEventIds", List.of());
        return clear;
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void invalidRevisionCannotEstablishOrdering(long revision) {
        var payload = emptyConnection();
        payload.put("connectionRevision", revision);
        assertThatThrownBy(() -> deliver("WeaverConnectionStatePublished", payload))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(state.actor(actor).links()).isEmpty();
    }

    @Test
    void firstRevisionUpgradesLegacyStateAndConflictsAreScopedToOneActor() {
        var payload = emptyConnection();
        String type = "WeaverConnectionStatePublished";
        deliver(type, payload);
        assertThat(state.actor(actor).links().getFirst().revision()).isNull();
        state = json.readValue(json.writeValueAsString(state).replace(",\"revision\":null", ""), ObjectiveState.class);
        payload.put("connectionRevision", 1L);
        payload.put("pendingLink", Map.of(EVENT, event, OUTCOME, c));
        deliver(type, payload);
        deliver(type, payload);
        var original = state.actor(actor).links().getFirst();
        assertThat(original.revision()).isEqualTo(1L);
        assertThat(original.pending()).isEqualTo(new ObjectiveState.Target(event, c));
        payload.remove("pendingLink");
        assertThatThrownBy(() -> deliver(type, payload)).hasMessageContaining("Conflicting connection revision");
        var other = UUID.randomUUID();
        payload.put(PLAYER, other);
        deliver(type, payload);
        assertThat(state.actor(other).links().getFirst().pending()).isNull();
        assertThat(state.actor(actor).links()).containsExactly(original);
    }

    @Test
    void clearSurvivesRestartAndRejectsLegacyAndLowerRevisionsAtTheSameTime() {
        var clear = emptyConnection();
        clear.put("connectionRevision", 2L);
        deliver("WeaverConnectionStatePublished", clear);
        state = json.readValue(json.writeValueAsBytes(state), ObjectiveState.class);
        clear.put("pendingLink", Map.of(EVENT, event, OUTCOME, c));
        clear.put("connectionRevision", 1L);
        deliver("WeaverConnectionStatePublished", clear);
        clear.remove("connectionRevision");
        deliver("WeaverConnectionStatePublished", clear);
        var latest = state.actor(actor).links().getFirst();
        assertThat(latest.revision()).isEqualTo(2L);
        assertThat(latest.pending()).isNull();
    }

    @Test
    void connectionFactsAreScopedToTheActor() {
        var history = List.of(Map.of(EVENT, event, OUTCOME, b, ERA, 1));
        deliver(
                "WeaverConnectionStatePublished",
                Map.of(
                        GAME_ID,
                        game,
                        ERA,
                        2,
                        PLAYER,
                        actor,
                        "confirmedHistory",
                        history,
                        "activeLinks",
                        history,
                        "successorThemes",
                        List.of(),
                        "openingMatchingEventIds",
                        List.of(),
                        "pendingLink",
                        Map.of(EVENT, event, OUTCOME, c)));
        assertThat(state.actor(actor).links().getFirst().pending()).isEqualTo(new ObjectiveState.Target(event, c));
        assertThat(state.actor(UUID.randomUUID()).links()).isEmpty();
    }
}
