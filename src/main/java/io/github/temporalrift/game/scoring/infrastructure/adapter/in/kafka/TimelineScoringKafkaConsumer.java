package io.github.temporalrift.game.scoring.infrastructure.adapter.in.kafka;

import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ANNIHILATION_RESOLVED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CHAIN_BROKEN_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CHAIN_COMPLETED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CHAIN_LINK_ADDED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CHAIN_LINK_INVALIDATED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CORRUPT_INVERSION_CONFIRMED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ERA_RESOLUTION_COMPLETED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.MIMIC_COPY_RESOLVED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.OUTCOME_APPLIED_EVENT_TYPE;
import static io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.PARADOX_CASCADED_EVENT_TYPE;

import java.util.Set;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.AnnihilationResolvedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainBrokenPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainLinkAddedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainLinkInvalidatedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CorruptInversionConfirmedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.MimicCopyResolvedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.OutcomeAppliedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ParadoxCascadedPayload;
import io.github.temporalrift.game.scoring.application.command.EraScoringCompletionChecker;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository.Receipt;
import io.github.temporalrift.game.scoring.domain.port.out.TimelineOutcomeInboxRepository;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.MessagePayloads;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.TimelineEventEnvelope;

@Component
class TimelineScoringKafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(TimelineScoringKafkaConsumer.class);

    private static final String CONSUMER = EraScoringContextRepository.TIMELINE_CONSUMER;
    private static final Set<String> SUPPORTED_EVENT_TYPES = Set.of(
            OUTCOME_APPLIED_EVENT_TYPE,
            CHAIN_LINK_ADDED_EVENT_TYPE,
            CHAIN_COMPLETED_EVENT_TYPE,
            CHAIN_BROKEN_EVENT_TYPE,
            CHAIN_LINK_INVALIDATED_EVENT_TYPE,
            ERA_RESOLUTION_COMPLETED_EVENT_TYPE,
            PARADOX_CASCADED_EVENT_TYPE,
            CORRUPT_INVERSION_CONFIRMED_EVENT_TYPE,
            ANNIHILATION_RESOLVED_EVENT_TYPE,
            MIMIC_COPY_RESOLVED_EVENT_TYPE);

    private final ProcessedEventRepository processedEventRepository;
    private final TimelineOutcomeInboxRepository outcomeInboxRepository;
    private final EraScoringContextRepository contextRepository;
    private final EraScoringCompletionChecker completionChecker;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final TimelineScoringWireMapper wireMapper;
    private final ObjectMapper objectMapper;
    private final GameEditionRepository editions;

    TimelineScoringKafkaConsumer(
            ProcessedEventRepository processedEventRepository,
            TimelineOutcomeInboxRepository outcomeInboxRepository,
            EraScoringContextRepository contextRepository,
            EraScoringCompletionChecker completionChecker,
            ApplicationEventPublisher applicationEventPublisher,
            TimelineScoringWireMapper wireMapper,
            GameEditionRepository editions,
            ObjectMapper objectMapper) {
        this.editions = editions;
        this.processedEventRepository = processedEventRepository;
        this.outcomeInboxRepository = outcomeInboxRepository;
        this.contextRepository = contextRepository;
        this.completionChecker = completionChecker;
        this.applicationEventPublisher = applicationEventPublisher;
        this.wireMapper = wireMapper;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(topics = "timeline.events", groupId = "game-service.scoring.timeline-events")
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handle(Message<Object> message) {
        var envelope = TimelineEventEnvelope.from(message);
        if (envelope.eventId() == null || MessagePayloads.isEmpty(message)) {
            log.warn("Malformed record on timeline.events (missing eventId header or payload) — discarding");
            return;
        }
        if (!SUPPORTED_EVENT_TYPES.contains(envelope.eventType())) {
            return;
        }
        // Check version before claiming: claiming an unsupported version would permanently mark the
        // event processed, so it could never be reprocessed once this consumer learns to handle it.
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
            case OUTCOME_APPLIED_EVENT_TYPE -> handleOutcomeApplied(message, envelope);
            case CHAIN_LINK_ADDED_EVENT_TYPE -> handleChainLinkAdded(message, envelope);
            case CHAIN_COMPLETED_EVENT_TYPE -> handleChainCompleted(message, envelope);
            case CHAIN_BROKEN_EVENT_TYPE -> handleChainBroken(message, envelope);
            case CHAIN_LINK_INVALIDATED_EVENT_TYPE -> handleChainLinkInvalidated(message, envelope);
            case ERA_RESOLUTION_COMPLETED_EVENT_TYPE -> handleEraResolutionCompleted(message, envelope);
            case PARADOX_CASCADED_EVENT_TYPE -> handleParadoxCascaded(message, envelope);
            case CORRUPT_INVERSION_CONFIRMED_EVENT_TYPE -> handleCorruptInversionConfirmed(message, envelope);
            case ANNIHILATION_RESOLVED_EVENT_TYPE -> handleAnnihilationResolved(message, envelope);
            case MIMIC_COPY_RESOLVED_EVENT_TYPE -> handleMimicCopyResolved(message, envelope);
            default -> throw new IllegalStateException("Unreachable event type: " + envelope.eventType());
        }
    }

    private void handleOutcomeApplied(Message<Object> message, TimelineEventEnvelope envelope) {
        var outcome = wireMapper.fromWire(read(message, OutcomeAppliedPayload.class));
        if (!envelope.matchesGameId(outcome.gameId())) {
            return;
        }
        outcomeInboxRepository.save(outcome);
        contextRepository.resolveRevisionistActions(outcome.gameId(), outcome.eraNumber());
        contextRepository
                .resolveActivistDeclarations(outcome.gameId(), outcome.eraNumber())
                .forEach(applicationEventPublisher::publishEvent);
        completionChecker.tryComplete(outcome.gameId(), outcome.eraNumber());
    }

    private void handleChainLinkAdded(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, ChainLinkAddedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.recordChainFact(
                envelope.eventId(),
                event.gameId(),
                event.playerId(),
                event.chainId(),
                ScoreReason.CHAIN_LINK_ADDED,
                event.eraNumber());
        completionChecker.tryComplete(event.gameId(), event.eraNumber());
    }

    private void handleChainCompleted(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, ChainCompletedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.recordChainFact(
                envelope.eventId(),
                event.gameId(),
                event.playerId(),
                event.chainId(),
                ScoreReason.CHAIN_COMPLETED,
                event.eraNumber());
        completionChecker.tryComplete(event.gameId(), event.eraNumber());
    }

    private void handleChainBroken(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, ChainBrokenPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.recordChainFact(
                envelope.eventId(),
                event.gameId(),
                event.playerId(),
                event.chainId(),
                ScoreReason.CHAIN_BROKEN,
                event.eraNumber());
        completionChecker.tryComplete(event.gameId(), event.eraNumber());
    }

    private void handleChainLinkInvalidated(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, ChainLinkInvalidatedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        if (event.isMiss()) {
            contextRepository.recordChainFact(
                    envelope.eventId(),
                    event.gameId(),
                    event.playerId(),
                    event.chainId(),
                    ScoreReason.CHAIN_LINK_MISSED,
                    event.eraNumber());
        } else {
            // Era scoring decides from the era's erasures whether this clear voided the link.
            contextRepository.recordClearedLink(envelope.eventId(), event);
        }
        completionChecker.tryComplete(event.gameId(), event.eraNumber());
    }

    private void handleMimicCopyResolved(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, MimicCopyResolvedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.recordMimicCopy(event);
        received(envelope, event.gameId(), event.eraNumber(), Receipt.MIMIC);
    }

    private void handleParadoxCascaded(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, ParadoxCascadedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.recordParadoxCascadeFact(
                event.gameId(),
                event.eraNumber(),
                event.paradoxId(),
                event.affectedEventId(),
                event.detonatedByPlayerIds());
        completionChecker.tryComplete(event.gameId(), event.eraNumber());
    }

    private void handleCorruptInversionConfirmed(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, CorruptInversionConfirmedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.confirmCorruptInversionForTarget(
                event.gameId(),
                event.eraNumber(),
                event.corruptingPlayerId(),
                event.targetEventId(),
                event.tookEffect());
        received(envelope, event.gameId(), event.eraNumber(), Receipt.ACTION);
    }

    private void handleAnnihilationResolved(Message<Object> message, TimelineEventEnvelope envelope) {
        var event = wireMapper.fromWire(read(message, AnnihilationResolvedPayload.class));
        if (!envelope.matchesGameId(event.gameId())) {
            return;
        }
        contextRepository.recordAnnihilation(event);
        received(envelope, event.gameId(), event.eraNumber(), Receipt.ACTION);
    }

    // The global delivery claim alone cannot prove that the correct era and category were applied.
    private void received(TimelineEventEnvelope envelope, UUID gameId, int eraNumber, Receipt receipt) {
        processedEventRepository.tryMarkProcessed(envelope.eventId(), receipt.consumer(gameId, eraNumber));
        completionChecker.tryComplete(gameId, eraNumber);
    }

    private void handleEraResolutionCompleted(Message<Object> message, TimelineEventEnvelope envelope) {
        var resolution = wireMapper.fromWire(read(message, EraResolutionCompletedPayload.class));
        if (!envelope.matchesGameId(resolution.gameId())) {
            return;
        }
        if (editions.find(resolution.gameId()).isPresent()) {
            return;
        }
        contextRepository.saveEraResolutionCompleted(resolution);
        contextRepository.resolveRevisionistActions(resolution.gameId(), resolution.eraNumber());
        contextRepository
                .resolveActivistDeclarations(resolution.gameId(), resolution.eraNumber())
                .forEach(applicationEventPublisher::publishEvent);
        completionChecker.tryComplete(resolution.gameId(), resolution.eraNumber());
    }

    private <T> T read(Message<Object> message, Class<T> type) {
        return MessagePayloads.read(objectMapper, message, type);
    }
}
