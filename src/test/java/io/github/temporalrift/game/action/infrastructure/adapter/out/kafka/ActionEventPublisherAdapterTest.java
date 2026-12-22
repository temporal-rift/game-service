package io.github.temporalrift.game.action.infrastructure.adapter.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ActionRoundPassedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ActionRoundStartedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ActionRoundTimerExpiredPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ActivistDeclarationRecordedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.CardPlayedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.DeclarationOptionsOfferedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.DeclarationWindowOpenedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ExposeBehaviorChangedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ExposeSignatureRevealedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.HandCardInterceptedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.InfluenceTracedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ParadoxResolutionCardPlayedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ParadoxResolutionCardsOfferedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.ParadoxResolutionPassedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.PlayerJammedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.PlayerSkippedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.RoundSummaryPublishedPayload;
import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract.SpecialActionPlayedPayload;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistDeclarationMode;
import io.github.temporalrift.game.action.domain.activisterastate.ProbabilityInfluenceSignature;
import io.github.temporalrift.game.action.domain.event.ActionEventPayload;
import io.github.temporalrift.game.action.domain.event.ActionRoundPassed;
import io.github.temporalrift.game.action.domain.event.ActionRoundStarted;
import io.github.temporalrift.game.action.domain.event.ActionRoundTimerExpired;
import io.github.temporalrift.game.action.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.action.domain.event.ActorRoundPlanLocked;
import io.github.temporalrift.game.action.domain.event.CardPlayed;
import io.github.temporalrift.game.action.domain.event.DeclarationOptionsOffered;
import io.github.temporalrift.game.action.domain.event.DeclarationWindowOpened;
import io.github.temporalrift.game.action.domain.event.ExposeBehaviorChanged;
import io.github.temporalrift.game.action.domain.event.ExposeSignatureRevealed;
import io.github.temporalrift.game.action.domain.event.HandCardIntercepted;
import io.github.temporalrift.game.action.domain.event.InfluenceTraced;
import io.github.temporalrift.game.action.domain.event.ParadoxResolutionCardPlayed;
import io.github.temporalrift.game.action.domain.event.ParadoxResolutionCardsOffered;
import io.github.temporalrift.game.action.domain.event.ParadoxResolutionPassed;
import io.github.temporalrift.game.action.domain.event.PlayerJammed;
import io.github.temporalrift.game.action.domain.event.PlayerSkipped;
import io.github.temporalrift.game.action.domain.event.RoundParticipantReady;
import io.github.temporalrift.game.action.domain.event.RoundResolutionRequested;
import io.github.temporalrift.game.action.domain.event.RoundSummaryPublished;
import io.github.temporalrift.game.action.domain.event.SpecialActionAvailabilityReported;
import io.github.temporalrift.game.action.domain.event.SpecialActionPlayed;
import io.github.temporalrift.game.shared.domain.event.ActionRoundClosed;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEvent;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEventPublisher;

@ExtendWith(MockitoExtension.class)
class ActionEventPublisherAdapterTest {

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    ActionEventWireMapper mapper;

    @Mock
    OutboundIntegrationEventPublisher outboundEvents;

    @Test
    void lockedPlanPublishesPrivateReceiptAndPublicReadinessAndFrozenInputUsesRestrictedChannel() {
        var actor = UUID.randomUUID();
        var target = UUID.randomUUID();
        var outcome = UUID.randomUUID();
        var gameId = UUID.randomUUID();
        var cardId = UUID.randomUUID();
        var clock = Clock.systemUTC();
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(
                        gameId, 1, 1, 60, ActionMode.TWO_SLOT, clock.instant().plusSeconds(60)),
                List.of(actor));
        var choice = new RoundPlan.Card(cardId, target, null, null, outcome, null, null, null);
        round.acceptPlan(
                new RoundPlan(UUID.randomUUID(), actor, choice, null),
                new SubmittedAction.CardAction(
                        actor, cardId, CardType.PUSH, CardGrade.I, target, null, null, outcome, null, null, null),
                null,
                clock.instant());
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var adapter = new ActionEventPublisherAdapter(
                    applicationEventPublisher,
                    mapper,
                    new OutboundIntegrationEventPublisher(
                            applicationEventPublisher, JsonMapper.builder().build(), factory.getValidator()));
            round.pullEvents().forEach(event -> {
                if (event instanceof ActorRoundPlanLocked locked) {
                    adapter.publish(envelope(gameId, locked));
                } else if (event instanceof RoundParticipantReady ready) {
                    adapter.publish(envelope(gameId, ready));
                }
            });
            round.close("ALL_SUBMITTED");
            var frozenInput = round.pullEvents().stream()
                    .filter(RoundResolutionRequested.class::isInstance)
                    .map(RoundResolutionRequested.class::cast)
                    .findFirst()
                    .orElseThrow();
            adapter.publishFrozenRound(DomainEventEnvelope.create(
                    round.id(),
                    ActionRound.AGGREGATE_TYPE,
                    gameId,
                    DomainEventEnvelope.SCHEMA_VERSION_V1,
                    frozenInput,
                    clock));
        }
        var messages = ArgumentCaptor.forClass(OutboundIntegrationEvent.class);
        then(applicationEventPublisher).should(times(3)).publishEvent(messages.capture());
        var receipt = messages.getAllValues().getFirst();
        var ready = messages.getAllValues().get(1);
        var frozen = messages.getAllValues().getLast();
        assertThat(receipt.eventType()).isEqualTo("ActorRoundPlanLocked");
        assertThat(receipt.channel()).isEqualTo(OutboundIntegrationEventPublisher.ACTOR_ROUND_PLANS_CHANNEL);
        assertThat(receipt.payload().at("/plan/card/targetEventId").asString()).isEqualTo(target.toString());
        assertThat(ready.eventType()).isEqualTo("RoundParticipantReady");
        assertThat(ready.channel()).isEqualTo(OutboundIntegrationEventPublisher.GAME_EVENTS_CHANNEL);
        assertThat(ready.payload().toString()).doesNotContain(target.toString(), cardId.toString(), "planId");
        assertThat(frozen.channel()).isEqualTo(OutboundIntegrationEventPublisher.ROUND_RESOLUTION_CHANNEL);
        assertThat(frozen.payload().at("/plans/0/card/targetEventId").asString())
                .isEqualTo(target.toString());
    }

    @Test
    void publishRoundClosed_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var payload = new ActionRoundClosed(gameId, 1, 2, "ALL_SUBMITTED", 3);
        var event = DomainEventEnvelope.create(UUID.randomUUID(), "ActionRound", gameId, 1, payload, Clock.systemUTC());

        adapter.publishRoundClosed(event);

        then(outboundEvents).should().publish(eq("ActionRoundClosed"), any(), eq(event));
    }

    @Test
    void publishInfluenceTraced_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var traced = new InfluenceTraced(
                gameId, 2, 1, UUID.randomUUID(), UUID.randomUUID(), List.of(UUID.randomUUID()), List.of());
        var wire = mock(InfluenceTracedPayload.class);
        var event = envelope(gameId, traced);
        given(mapper.toWire(traced)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("InfluenceTraced"), same(wire), same(event));
    }

    @Test
    void publishHandCardIntercepted_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var intercepted = new HandCardIntercepted(gameId, 2, 1, UUID.randomUUID(), UUID.randomUUID(), List.of());
        var wire = mock(HandCardInterceptedPayload.class);
        var event = envelope(gameId, intercepted);
        given(mapper.toWire(intercepted)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("HandCardIntercepted"), same(wire), same(event));
    }

    @Test
    void publishActionRoundPassed_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var passed = new ActionRoundPassed(gameId, 2, 1, UUID.randomUUID());
        var wire = mock(ActionRoundPassedPayload.class);
        var event = envelope(gameId, passed);
        given(mapper.toWire(passed)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("ActionRoundPassed"), same(wire), same(event));
    }

    @Test
    void publishParadoxResolutionCardsOffered_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var offered = new ParadoxResolutionCardsOffered(gameId, 2, UUID.randomUUID(), List.of());
        var wire = mock(ParadoxResolutionCardsOfferedPayload.class);
        var event = envelope(gameId, offered);
        given(mapper.toWire(offered)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("ParadoxResolutionCardsOffered"), same(wire), same(event));
    }

    @Test
    void publishDeclarationWindowOpened_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var opened = new DeclarationWindowOpened(gameId, 2, Instant.parse("2030-01-01T10:00:30Z"));
        var wire = mock(DeclarationWindowOpenedPayload.class);
        var event = envelope(gameId, opened);
        given(mapper.toWire(opened)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("DeclarationWindowOpened"), same(wire), same(event));
    }

    @Test
    void publishDeclarationOptionsOffered_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var offered =
                new DeclarationOptionsOffered(gameId, 2, UUID.randomUUID(), List.of(ActivistDeclarationMode.RALLY));
        var wire = mock(DeclarationOptionsOfferedPayload.class);
        var event = envelope(gameId, offered);
        given(mapper.toWire(offered)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("DeclarationOptionsOffered"), same(wire), same(event));
    }

    @Test
    void publish_usesAsyncApiMessageNamesRatherThanBindingNames() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();

        var activistDeclarationRecorded = new ActivistDeclarationRecorded(
                gameId, 1, 2, playerId, ActivistDeclarationMode.RALLY, UUID.randomUUID(), UUID.randomUUID());
        var activistDeclarationRecordedWire = mock(ActivistDeclarationRecordedPayload.class);
        given(mapper.toWire(activistDeclarationRecorded)).willReturn(activistDeclarationRecordedWire);

        var actionRoundStarted = new ActionRoundStarted(gameId, 1, 2, 30, List.of(playerId));
        var actionRoundStartedWire = mock(ActionRoundStartedPayload.class);
        given(mapper.toWire(actionRoundStarted)).willReturn(actionRoundStartedWire);

        var cardPlayed = new CardPlayed(
                gameId,
                1,
                2,
                playerId,
                UUID.randomUUID(),
                CardType.PUSH,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                null);
        var cardPlayedWire = mock(CardPlayedPayload.class);
        given(mapper.toWire(cardPlayed)).willReturn(cardPlayedWire);

        var exposeSignatureRevealed = new ExposeSignatureRevealed(
                gameId,
                1,
                2,
                playerId,
                UUID.randomUUID(),
                new ProbabilityInfluenceSignature(
                        CardType.PUSH, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        var exposeSignatureRevealedWire = mock(ExposeSignatureRevealedPayload.class);
        given(mapper.toWire(exposeSignatureRevealed)).willReturn(exposeSignatureRevealedWire);

        var exposeBehaviorChanged = new ExposeBehaviorChanged(gameId, 1, 2, playerId, UUID.randomUUID());
        var exposeBehaviorChangedWire = mock(ExposeBehaviorChangedPayload.class);
        given(mapper.toWire(exposeBehaviorChanged)).willReturn(exposeBehaviorChangedWire);

        var specialActionPlayed = new SpecialActionPlayed(
                gameId,
                1,
                2,
                playerId,
                Faction.ERASERS,
                SpecialAction.ANNIHILATE,
                null,
                null,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID());
        var specialActionPlayedWire = mock(SpecialActionPlayedPayload.class);
        given(mapper.toWire(specialActionPlayed)).willReturn(specialActionPlayedWire);

        var actionRoundTimerExpired = new ActionRoundTimerExpired(gameId, 1, 2, List.of(playerId));
        var actionRoundTimerExpiredWire = mock(ActionRoundTimerExpiredPayload.class);
        given(mapper.toWire(actionRoundTimerExpired)).willReturn(actionRoundTimerExpiredWire);

        var playerSkipped = new PlayerSkipped(gameId, 1, 2, playerId, "NO_ACTION");
        var playerSkippedWire = mock(PlayerSkippedPayload.class);
        given(mapper.toWire(playerSkipped)).willReturn(playerSkippedWire);

        var roundSummaryPublished = new RoundSummaryPublished(gameId, 1, 2, List.of());
        var roundSummaryPublishedWire = mock(RoundSummaryPublishedPayload.class);
        given(mapper.toWire(roundSummaryPublished)).willReturn(roundSummaryPublishedWire);

        var paradoxResolutionCardPlayed = new ParadoxResolutionCardPlayed(
                gameId, 1, playerId, UUID.randomUUID(), CardType.STABILIZE, UUID.randomUUID(), UUID.randomUUID());
        var paradoxResolutionCardPlayedWire = mock(ParadoxResolutionCardPlayedPayload.class);
        given(mapper.toWire(paradoxResolutionCardPlayed)).willReturn(paradoxResolutionCardPlayedWire);

        var paradoxResolutionPassed = new ParadoxResolutionPassed(gameId, 1, playerId);
        var paradoxResolutionPassedWire = mock(ParadoxResolutionPassedPayload.class);
        given(mapper.toWire(paradoxResolutionPassed)).willReturn(paradoxResolutionPassedWire);

        var playerJammed = new PlayerJammed(gameId, 1, playerId, 2);
        var playerJammedWire = mock(PlayerJammedPayload.class);
        given(mapper.toWire(playerJammed)).willReturn(playerJammedWire);

        var handCardIntercepted = new HandCardIntercepted(gameId, 1, 2, playerId, UUID.randomUUID(), List.of());
        var handCardInterceptedWire = mock(HandCardInterceptedPayload.class);
        given(mapper.toWire(handCardIntercepted)).willReturn(handCardInterceptedWire);

        var activistDeclarationRecordedEnvelope = envelope(gameId, activistDeclarationRecorded);
        var actionRoundStartedEnvelope = envelope(gameId, actionRoundStarted);
        var cardPlayedEnvelope = envelope(gameId, cardPlayed);
        var exposeSignatureRevealedEnvelope = envelope(gameId, exposeSignatureRevealed);
        var exposeBehaviorChangedEnvelope = envelope(gameId, exposeBehaviorChanged);
        var specialActionPlayedEnvelope = envelope(gameId, specialActionPlayed);
        var actionRoundTimerExpiredEnvelope = envelope(gameId, actionRoundTimerExpired);
        var playerSkippedEnvelope = envelope(gameId, playerSkipped);
        var roundSummaryPublishedEnvelope = envelope(gameId, roundSummaryPublished);
        var paradoxResolutionCardPlayedEnvelope = envelope(gameId, paradoxResolutionCardPlayed);
        var paradoxResolutionPassedEnvelope = envelope(gameId, paradoxResolutionPassed);
        var playerJammedEnvelope = envelope(gameId, playerJammed);
        var handCardInterceptedEnvelope = envelope(gameId, handCardIntercepted);

        adapter.publish(activistDeclarationRecordedEnvelope);
        adapter.publish(actionRoundStartedEnvelope);
        adapter.publish(cardPlayedEnvelope);
        adapter.publish(exposeSignatureRevealedEnvelope);
        adapter.publish(exposeBehaviorChangedEnvelope);
        adapter.publish(specialActionPlayedEnvelope);
        adapter.publish(actionRoundTimerExpiredEnvelope);
        adapter.publish(playerSkippedEnvelope);
        adapter.publish(roundSummaryPublishedEnvelope);
        adapter.publish(paradoxResolutionCardPlayedEnvelope);
        adapter.publish(paradoxResolutionPassedEnvelope);
        adapter.publish(playerJammedEnvelope);
        adapter.publish(handCardInterceptedEnvelope);

        then(outboundEvents)
                .should()
                .publish(
                        eq("ActivistDeclarationRecorded"),
                        same(activistDeclarationRecordedWire),
                        same(activistDeclarationRecordedEnvelope));
        then(outboundEvents)
                .should()
                .publish(eq("ActionRoundStarted"), same(actionRoundStartedWire), same(actionRoundStartedEnvelope));
        then(outboundEvents).should().publish(eq("CardPlayed"), same(cardPlayedWire), same(cardPlayedEnvelope));
        then(outboundEvents)
                .should()
                .publish(
                        eq("ExposeSignatureRevealed"),
                        same(exposeSignatureRevealedWire),
                        same(exposeSignatureRevealedEnvelope));
        then(outboundEvents)
                .should()
                .publish(
                        eq("ExposeBehaviorChanged"),
                        same(exposeBehaviorChangedWire),
                        same(exposeBehaviorChangedEnvelope));
        then(outboundEvents)
                .should()
                .publish(eq("SpecialActionPlayed"), same(specialActionPlayedWire), same(specialActionPlayedEnvelope));
        then(outboundEvents)
                .should()
                .publish(
                        eq("ActionRoundTimerExpired"),
                        same(actionRoundTimerExpiredWire),
                        same(actionRoundTimerExpiredEnvelope));
        then(outboundEvents)
                .should()
                .publish(eq("PlayerSkipped"), same(playerSkippedWire), same(playerSkippedEnvelope));
        then(outboundEvents)
                .should()
                .publish(
                        eq("ParadoxResolutionPassed"),
                        same(paradoxResolutionPassedWire),
                        same(paradoxResolutionPassedEnvelope));
        then(outboundEvents)
                .should()
                .publish(
                        eq("RoundSummaryPublished"),
                        same(roundSummaryPublishedWire),
                        same(roundSummaryPublishedEnvelope));
        then(outboundEvents)
                .should()
                .publish(
                        eq("ParadoxResolutionCardPlayed"),
                        same(paradoxResolutionCardPlayedWire),
                        same(paradoxResolutionCardPlayedEnvelope));
        then(outboundEvents).should().publish(eq("PlayerJammed"), same(playerJammedWire), same(playerJammedEnvelope));
        then(outboundEvents)
                .should()
                .publish(eq("HandCardIntercepted"), same(handCardInterceptedWire), same(handCardInterceptedEnvelope));
    }

    @Test
    void publishSpecialActionAvailabilityReported_usesStableMessageType() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var gameId = UUID.randomUUID();
        var reported = new SpecialActionAvailabilityReported(gameId, 1, 2, UUID.randomUUID(), List.of());
        var wire = mock(GeneratedChannelContract.SpecialActionAvailabilityReportedPayload.class);
        var event = envelope(gameId, reported);
        given(mapper.toWire(reported)).willReturn(wire);

        adapter.publish(event);

        then(outboundEvents).should().publish(eq("SpecialActionAvailabilityReported"), same(wire), same(event));
    }

    @Test
    void publishInternally_delegatesPayload() {
        var adapter = new ActionEventPublisherAdapter(applicationEventPublisher, mapper, outboundEvents);
        var payload = new ActionRoundClosed(UUID.randomUUID(), 1, 2, "ALL_SUBMITTED", 3);

        adapter.publishInternally(payload);

        then(applicationEventPublisher).should().publishEvent(payload);
    }

    private static DomainEventEnvelope<ActionEventPayload> envelope(UUID gameId, ActionEventPayload payload) {
        return DomainEventEnvelope.create(UUID.randomUUID(), "ActionRound", gameId, 1, payload, Clock.systemUTC());
    }
}
