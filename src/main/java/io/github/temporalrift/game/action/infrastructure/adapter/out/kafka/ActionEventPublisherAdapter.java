package io.github.temporalrift.game.action.infrastructure.adapter.out.kafka;

import static io.github.temporalrift.asyncapi.roundresolutionevents.GeneratedChannelContract.ActionMode.TWO_SLOT;

import jakarta.validation.Validator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.actionevents.GeneratedChannelContract;
import io.github.temporalrift.asyncapi.actorroundplanevents.GeneratedChannelContract.ActorRoundPlanLockedPayload;
import io.github.temporalrift.asyncapi.roundresolutionevents.GeneratedChannelContract.FrozenRoundPlan;
import io.github.temporalrift.asyncapi.roundresolutionevents.GeneratedChannelContract.RoundResolutionRequestedPayload;
import io.github.temporalrift.asyncapi.roundresolutionevents.GeneratedChannelContract.RoundSlotTarget;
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
import io.github.temporalrift.game.action.domain.event.RoundActionModeSelected;
import io.github.temporalrift.game.action.domain.event.RoundParticipantReady;
import io.github.temporalrift.game.action.domain.event.RoundResolutionRequested;
import io.github.temporalrift.game.action.domain.event.RoundSummaryPublished;
import io.github.temporalrift.game.action.domain.event.SpecialActionAvailabilityReported;
import io.github.temporalrift.game.action.domain.event.SpecialActionPlayed;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.shared.domain.event.ActionRoundClosed;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEventPublisher;

/** Publishes action events and restricted round facts through durable outbound channels. */
@Component
class ActionEventPublisherAdapter implements ActionEventPublisher {

    private final ApplicationEventPublisher applicationEventPublisher;
    private final ActionEventWireMapper mapper;
    private final OutboundIntegrationEventPublisher outboundEvents;

    @Autowired
    ActionEventPublisherAdapter(
            ApplicationEventPublisher applicationEventPublisher,
            ActionEventWireMapper mapper,
            ObjectMapper objectMapper,
            Validator validator) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.mapper = mapper;
        this.outboundEvents = new OutboundIntegrationEventPublisher(applicationEventPublisher, objectMapper, validator);
    }

    ActionEventPublisherAdapter(
            ApplicationEventPublisher applicationEventPublisher,
            ActionEventWireMapper mapper,
            OutboundIntegrationEventPublisher outboundEvents) {
        this.applicationEventPublisher = applicationEventPublisher;
        this.mapper = mapper;
        this.outboundEvents = outboundEvents;
    }

    @Override
    public void publish(DomainEventEnvelope<ActionEventPayload> event) {
        switch (event.payload()) {
            case ActorRoundPlanLocked payload ->
                outboundEvents.publishTo(
                        OutboundIntegrationEventPublisher.ACTOR_ROUND_PLANS_CHANNEL,
                        "ActorRoundPlanLocked",
                        outboundEvents.toContract(payload, ActorRoundPlanLockedPayload.class),
                        event);
            case RoundParticipantReady payload ->
                outboundEvents.publish(
                        "RoundParticipantReady",
                        outboundEvents.toContract(payload, GeneratedChannelContract.RoundParticipantReadyPayload.class),
                        event);
            case RoundActionModeSelected payload ->
                outboundEvents.publish(
                        "RoundActionModeSelected",
                        outboundEvents.toContract(
                                payload, GeneratedChannelContract.RoundActionModeSelectedPayload.class),
                        event);
            case DeclarationWindowOpened payload ->
                outboundEvents.publish("DeclarationWindowOpened", mapper.toWire(payload), event);
            case DeclarationOptionsOffered payload ->
                outboundEvents.publish("DeclarationOptionsOffered", mapper.toWire(payload), event);
            case ActivistDeclarationRecorded payload ->
                outboundEvents.publish("ActivistDeclarationRecorded", mapper.toWire(payload), event);
            case ActionRoundStarted payload ->
                outboundEvents.publish("ActionRoundStarted", mapper.toWire(payload), event);
            case CardPlayed payload -> outboundEvents.publish("CardPlayed", mapper.toWire(payload), event);
            case ActionRoundPassed payload ->
                outboundEvents.publish("ActionRoundPassed", mapper.toWire(payload), event);
            case ExposeSignatureRevealed payload ->
                outboundEvents.publish("ExposeSignatureRevealed", mapper.toWire(payload), event);
            case ExposeBehaviorChanged payload ->
                outboundEvents.publish("ExposeBehaviorChanged", mapper.toWire(payload), event);
            case InfluenceTraced payload -> outboundEvents.publish("InfluenceTraced", mapper.toWire(payload), event);
            case HandCardIntercepted payload ->
                outboundEvents.publish("HandCardIntercepted", mapper.toWire(payload), event);
            case ParadoxResolutionCardPlayed payload ->
                outboundEvents.publish("ParadoxResolutionCardPlayed", mapper.toWire(payload), event);
            case ParadoxResolutionCardsOffered payload ->
                outboundEvents.publish("ParadoxResolutionCardsOffered", mapper.toWire(payload), event);
            case ParadoxResolutionPassed payload ->
                outboundEvents.publish("ParadoxResolutionPassed", mapper.toWire(payload), event);
            case PlayerJammed payload -> outboundEvents.publish("PlayerJammed", mapper.toWire(payload), event);
            case SpecialActionAvailabilityReported payload ->
                outboundEvents.publish("SpecialActionAvailabilityReported", mapper.toWire(payload), event);
            case SpecialActionPlayed payload ->
                outboundEvents.publish("SpecialActionPlayed", mapper.toWire(payload), event);
            case ActionRoundTimerExpired payload ->
                outboundEvents.publish("ActionRoundTimerExpired", mapper.toWire(payload), event);
            case PlayerSkipped payload -> outboundEvents.publish("PlayerSkipped", mapper.toWire(payload), event);
            case RoundSummaryPublished payload ->
                outboundEvents.publish("RoundSummaryPublished", mapper.toWire(payload), event);
        }
    }

    @Override
    public void publishRoundClosed(DomainEventEnvelope<ActionRoundClosed> event) {
        outboundEvents.publish("ActionRoundClosed", mapper.toWire(event.payload()), event);
    }

    @Override
    public void publishFrozenRound(DomainEventEnvelope<RoundResolutionRequested> event) {
        var frozen = event.payload();
        var plans = frozen.plans().stream()
                .map(plan -> outboundEvents.toContract(plan, FrozenRoundPlan.class))
                .toList();
        var cancellations = frozen.cancelledSlots().stream()
                .map(target -> outboundEvents.toContract(target, RoundSlotTarget.class))
                .toList();
        var payload = new RoundResolutionRequestedPayload(
                frozen.gameId(), frozen.eraNumber(), frozen.roundNumber(), TWO_SLOT, plans, cancellations);
        outboundEvents.publishTo(
                OutboundIntegrationEventPublisher.ROUND_RESOLUTION_CHANNEL, "RoundResolutionRequested", payload, event);
    }

    @Override
    public void publishInternally(Object payload) {
        applicationEventPublisher.publishEvent(payload);
    }
}
