package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.messaging.Message;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.game.session.application.saga.AbandonmentEndingPublisher;
import io.github.temporalrift.game.session.application.saga.PlayerAbandonmentProcessor;
import io.github.temporalrift.game.session.application.saga.ResolutionAppliedApplicationEvent;
import io.github.temporalrift.game.session.application.saga.TimelineCollapsePublisher;
import io.github.temporalrift.game.session.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameAlreadyOverException;
import io.github.temporalrift.game.session.domain.game.GameNotFoundException;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.session.domain.port.out.EraSagaRepository;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.MessagePayloads;
import io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka.TimelineEventEnvelope;

@Component
class EraResolutionCompletedKafkaConsumer {

    private static final Logger log = LoggerFactory.getLogger(EraResolutionCompletedKafkaConsumer.class);
    private static final String EVENT_TYPE = GeneratedChannelContract.ERA_RESOLUTION_COMPLETED_EVENT_TYPE;
    private static final String CONSUMER = "session.era-resolution-completed";

    private final ProcessedEventRepository processedEventRepository;
    private final EraSagaRepository eraSagaRepository;
    private final GameRepository gameRepository;
    private final TimelineCollapsePublisher collapsePublisher;
    private final PlayerAbandonmentProcessor abandonmentProcessor;
    private final AbandonmentEndingPublisher endingPublisher;
    private final SessionGameRulesPort gameRules;
    private final ObjectiveStateRepository states;
    private final TimelineSessionWireMapper wireMapper;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher applicationEventPublisher;

    EraResolutionCompletedKafkaConsumer(
            ProcessedEventRepository processedEventRepository,
            EraSagaRepository eraSagaRepository,
            GameRepository gameRepository,
            TimelineCollapsePublisher collapsePublisher,
            PlayerAbandonmentProcessor abandonmentProcessor,
            AbandonmentEndingPublisher endingPublisher,
            SessionGameRulesPort gameRules,
            ObjectiveStateRepository states,
            TimelineSessionWireMapper wireMapper,
            ObjectMapper objectMapper,
            ApplicationEventPublisher applicationEventPublisher) {
        this.processedEventRepository = processedEventRepository;
        this.eraSagaRepository = eraSagaRepository;
        this.gameRepository = gameRepository;
        this.collapsePublisher = collapsePublisher;
        this.abandonmentProcessor = abandonmentProcessor;
        this.endingPublisher = endingPublisher;
        this.gameRules = gameRules;
        this.states = states;
        this.wireMapper = wireMapper;
        this.objectMapper = objectMapper;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    @KafkaListener(topics = "timeline.events", groupId = "game-service.session.era-resolution-completed")
    @Transactional(propagation = REQUIRES_NEW)
    public void handle(Message<Object> message) {
        var envelope = TimelineEventEnvelope.from(message);
        if (envelope.eventId() == null || MessagePayloads.isEmpty(message)) {
            log.warn("Malformed record on timeline.events (missing eventId header or payload) — discarding");
            return;
        }
        if (!EVENT_TYPE.equals(envelope.eventType())) {
            return;
        }
        if (!envelope.hasVersion(DomainEventEnvelope.SCHEMA_VERSION_V1)) {
            log.warn(
                    "Unsupported {} envelope version {} for event {} — skipping",
                    EVENT_TYPE,
                    envelope.version(),
                    envelope.eventId());
            return;
        }
        if (!processedEventRepository.tryMarkProcessed(envelope.eventId(), CONSUMER)) {
            log.debug("Duplicate {} event {} ignored", EVENT_TYPE, envelope.eventId());
            return;
        }

        var resolution =
                wireMapper.fromWire(MessagePayloads.read(objectMapper, message, EraResolutionCompletedPayload.class));
        if (!envelope.matchesGameId(resolution.gameId())) {
            return;
        }

        // Lock in saga-then-game order to match EraSagaAdvancer and avoid lock-order deadlocks.
        var saga = eraSagaRepository.findByGameIdWithLock(resolution.gameId());
        var game = gameRepository
                .findByIdWithLock(resolution.gameId())
                .orElseThrow(() -> new GameNotFoundException(resolution.gameId()));
        if (game.objectiveMarkRules() != null) {
            saga.filter(state -> state.status() == EraSagaStatus.WAITING_SCORES
                            && state.eraNumber() == resolution.eraNumber()
                            && game.eraCounter() == state.eraNumber()
                            && game.status() == GameStatus.IN_PROGRESS
                            && !game.resolutionApplied(state.eraNumber()))
                    .ifPresent(state -> settleObjectives(game, state, resolution));
            return;
        }
        var carryOverEvents = carryOverEvents(resolution);
        var cascadedEventIds = cascadedEventIds(resolution);
        // Called even with an empty list so Game.collapsePending() always reflects this era's
        // actual cascades, not a stale value left over from an earlier era.
        final boolean collapseReached;
        try {
            collapseReached =
                    game.recordCascadedParadoxesInRevealOrder(cascadedEventIds, gameRules.maxCascadedParadoxes());
        } catch (GameAlreadyOverException _) {
            log.info("EraResolutionCompleted ignored for game {} — already over", resolution.gameId());
            return;
        }
        if (game.status() == GameStatus.IN_PROGRESS) {
            game.recordPendingCarryOverEvents(carryOverEvents);
        }
        game.markResolutionApplied(resolution.eraNumber());
        gameRepository.save(game);
        applicationEventPublisher.publishEvent(
                new ResolutionAppliedApplicationEvent(resolution.gameId(), resolution.eraNumber()));

        if (collapseReached) {
            finishCollapse(game, saga, resolution);
        }
    }

    private void settleObjectives(Game game, EraSagaState saga, EraResolutionCompleted resolution) {
        var state = states.findState(game.id()).orElseThrow();
        var recipients = new HashSet<>(resolution.eligiblePlayers(state, saga.playerIds()));
        var lobby = abandonmentProcessor.abandonDuePlayers(game);
        recipients.removeIf(lobby::isAbandoned);
        game.recordCascadedParadoxesInRevealOrder(cascadedEventIds(resolution), gameRules.maxCascadedParadoxes());
        game.recordPendingCarryOverEvents(
                saga.eraNumber() == game.objectiveMarkRules().maxEras()
                        ? List.of()
                        : carryOverEvents(resolution).stream().limit(1).toList());
        game.markResolutionApplied(saga.eraNumber());
        gameRepository.save(game);
        applicationEventPublisher.publishEvent(
                new ObjectiveEraSettled(game.id(), saga.eraNumber(), saga.playerIds(), recipients));
    }

    private static List<PendingCarryOverEvent> carryOverEvents(EraResolutionCompleted resolution) {
        return resolution.terminalResolutions().stream()
                .filter(entry -> entry.terminalState() == EraResolutionCompleted.TerminalState.CASCADED
                        || entry.terminalState() == EraResolutionCompleted.TerminalState.STALLED)
                .sorted(Comparator.comparingInt(EraResolutionCompleted.TerminalResolution::revealIndex))
                .map(entry -> new PendingCarryOverEvent(
                        entry.eventId(),
                        CarryOverState.valueOf(entry.terminalState().name())))
                .toList();
    }

    private static List<UUID> cascadedEventIds(EraResolutionCompleted resolution) {
        return resolution.terminalResolutions().stream()
                .filter(entry -> entry.terminalState() == EraResolutionCompleted.TerminalState.CASCADED)
                .sorted(Comparator.comparingInt(EraResolutionCompleted.TerminalResolution::revealIndex))
                .map(EraResolutionCompleted.TerminalResolution::eventId)
                .toList();
    }

    private void finishCollapse(Game game, Optional<EraSagaState> saga, EraResolutionCompleted resolution) {
        // Normal victory outranks same-era collapse: while the era saga still awaits this era's
        // scoring, the collapse fact stays recorded but undecided and EraSagaAdvancer makes the
        // single era-end decision once qualifiers are known. Only a late collapse — arriving after
        // the saga already left WAITING_SCORES — ends the game immediately. A newer era awaiting
        // scoring must also commit its totals before any ending is finalized.
        // A pre-scoring saga state for this era is not reachable here: timeline-service resolves
        // an era only on ResolutionStarted, which is relayed only after this same WAITING_SCORES
        // save commits (same transaction, Modulith outbox), so the barrier causally follows it.
        var lobby = abandonmentProcessor.abandonDuePlayers(game);
        // Waiting for the era's standings counts too: the era-end decision is still to come.
        var awaitingScoring = saga.filter(candidate -> candidate.status().awaitsEraEndDecision())
                .isPresent();
        if (awaitingScoring) {
            log.info(
                    "Collapse threshold reached for game {} era {} — deferring to scoring decision",
                    resolution.gameId(),
                    resolution.eraNumber());
            return;
        }
        if (game.status() != GameStatus.IN_PROGRESS) {
            log.info("EraResolutionCompleted ignored for game {} — already over", resolution.gameId());
            return;
        }
        saga.filter(state -> state.status() != EraSagaStatus.COMPLETED && state.status() != EraSagaStatus.FAILED)
                .ifPresent(state -> eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED)));
        if (lobby.contenders().isEmpty()) {
            game.endAbnormally();
            gameRepository.save(game);
            endingPublisher.publishAllPlayersAbandoned(game);
        } else {
            game.endByCollapse();
            gameRepository.save(game);
            collapsePublisher.publishCollapse(game, resolution.eraNumber());
        }
    }
}
