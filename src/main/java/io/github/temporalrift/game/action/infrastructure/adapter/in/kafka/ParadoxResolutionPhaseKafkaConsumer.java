package io.github.temporalrift.game.action.infrastructure.adapter.in.kafka;

import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ERA_RESOLUTION_COMPLETED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.PARADOX_RESOLUTION_PHASE_STARTED_EVENT_TYPE;
import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import java.util.LinkedHashSet;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ParadoxResolutionPhaseStartedPayload;
import io.github.temporalrift.game.action.application.ParadoxResolutionCardsOffering;
import io.github.temporalrift.game.action.domain.paradoxresolutionphase.ParadoxResolutionPhase;
import io.github.temporalrift.game.action.domain.port.out.ParadoxResolutionPhaseRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.action.domain.port.out.ReactiveOfferRepository;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.MessagePayloads;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.TimelineEventEnvelope;

@Component
class ParadoxResolutionPhaseKafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(ParadoxResolutionPhaseKafkaConsumer.class);
    private static final String CONSUMER = "action.paradox-resolution-phase";

    private final ProcessedEventRepository processedEventRepository;
    private final ParadoxResolutionPhaseRepository phaseRepository;
    private final PlayerStateRepository playerStateRepository;
    private final ReactiveOfferRepository reactiveOfferRepository;
    private final ParadoxResolutionCardsOffering cardsOffering;
    private final ObjectMapper objectMapper;

    ParadoxResolutionPhaseKafkaConsumer(
            ProcessedEventRepository processedEventRepository,
            ParadoxResolutionPhaseRepository phaseRepository,
            PlayerStateRepository playerStateRepository,
            ReactiveOfferRepository reactiveOfferRepository,
            ParadoxResolutionCardsOffering cardsOffering,
            ObjectMapper objectMapper) {
        this.processedEventRepository = processedEventRepository;
        this.phaseRepository = phaseRepository;
        this.playerStateRepository = playerStateRepository;
        this.reactiveOfferRepository = reactiveOfferRepository;
        this.cardsOffering = cardsOffering;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "timeline.events", groupId = "game-service.action.paradox-resolution-phase")
    @Transactional(propagation = REQUIRES_NEW)
    public void handle(Message<Object> message) {
        var envelope = TimelineEventEnvelope.from(message);
        if (isMalformed(envelope, message)) {
            log.warn("Malformed record on timeline.events for paradox phase tracking — discarding");
            return;
        }
        if (!PARADOX_RESOLUTION_PHASE_STARTED_EVENT_TYPE.equals(envelope.eventType())
                && !ERA_RESOLUTION_COMPLETED_EVENT_TYPE.equals(envelope.eventType())) {
            return;
        }
        if (!envelope.hasVersion(DomainEventEnvelope.SCHEMA_VERSION_V1)) {
            log.warn(
                    "Unsupported {} envelope version {} for event {} — skipping",
                    envelope.eventType(),
                    envelope.version(),
                    envelope.eventId());
            return;
        }
        if (!processedEventRepository.tryMarkProcessed(envelope.eventId(), CONSUMER)) {
            log.debug("Duplicate {} event {} ignored", envelope.eventType(), envelope.eventId());
            return;
        }

        switch (envelope.eventType()) {
            case PARADOX_RESOLUTION_PHASE_STARTED_EVENT_TYPE -> openPhase(envelope, message);
            case ERA_RESOLUTION_COMPLETED_EVENT_TYPE -> closePhase(envelope, message);
            default -> throw new IllegalStateException("Unreachable event type: " + envelope.eventType());
        }
    }

    private boolean isMalformed(TimelineEventEnvelope envelope, Message<Object> message) {
        return envelope.eventId() == null
                || envelope.aggregateId() == null
                || envelope.gameId() == null
                || envelope.occurredAt() == null
                || MessagePayloads.isEmpty(message);
    }

    private void openPhase(TimelineEventEnvelope envelope, Message<Object> message) {
        var started = MessagePayloads.read(objectMapper, message, ParadoxResolutionPhaseStartedPayload.class);
        if (!envelope.matchesGameId(started.gameId())) {
            return;
        }
        var affectedEventIds = started.affectedEventIds() == null
                ? new LinkedHashSet<UUID>()
                : new LinkedHashSet<>(started.affectedEventIds());
        phaseRepository.lockParticipantRoster(started.gameId(), started.eraNumber());
        if (phaseRepository.isClosed(started.gameId(), started.eraNumber())) {
            return;
        }
        var existing = phaseRepository.findByGameIdAndEraNumber(started.gameId(), started.eraNumber());
        if (existing.isPresent()) {
            if (existing.get().recoverAffectedEventIds(affectedEventIds)) {
                phaseRepository.save(existing.get());
            }
            return;
        }
        var phase = new ParadoxResolutionPhase(
                envelope.eventId(),
                started.gameId(),
                started.eraNumber(),
                envelope.occurredAt().plusSeconds(started.timerSeconds()),
                affectedEventIds);
        phaseRepository.save(phase);
        offerResolutionCards(phase);
    }

    /**
     * Deals each known participant's private offer and publishes their eligible resolution cards. Offers are
     * created idempotently per player, so a redelivered phase fact never double-deals or republishes; a
     * participant still unknown here gets theirs when the hand projection adopts them.
     */
    private void offerResolutionCards(ParadoxResolutionPhase phase) {
        playerStateRepository
                .findAllByGameId(phase.gameId())
                .forEach(participant -> cardsOffering.offer(phase, participant));
    }

    private void closePhase(TimelineEventEnvelope envelope, Message<Object> message) {
        var completed = MessagePayloads.read(objectMapper, message, EraResolutionCompletedPayload.class);
        if (!envelope.matchesGameId(completed.gameId())) {
            return;
        }
        // A terminal fact can precede the start. Serialize even when there is no phase row to lock.
        phaseRepository.lockParticipantRoster(completed.gameId(), completed.eraNumber());
        phaseRepository.recordClosure(completed.gameId(), completed.eraNumber());
        phaseRepository
                .findByGameIdAndEraNumberWithLock(completed.gameId(), completed.eraNumber())
                .ifPresent(phase -> {
                    phase.close();
                    phaseRepository.save(phase);
                    reactiveOfferRepository
                            .findAllByGameIdAndEraNumberWithLock(completed.gameId(), completed.eraNumber())
                            .forEach(offer -> {
                                offer.expire();
                                reactiveOfferRepository.save(offer);
                            });
                });
    }
}
