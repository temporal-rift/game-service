package io.github.temporalrift.game.session.application.saga;

import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.session.application.dealing.WeightedCardDealer;
import io.github.temporalrift.game.session.domain.event.GameEndedAbnormally;
import io.github.temporalrift.game.session.domain.futureevent.FutureEventDefinition;
import io.github.temporalrift.game.session.domain.game.DrawnFutureEvent;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameNotFoundException;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.game.InsufficientDeckException;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.session.domain.port.out.FutureEventCatalogPort;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.application.SagaHandoffPublisher;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.event.OpeningReady;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.EntropyCoordinate;
import io.github.temporalrift.game.shared.domain.model.IdentityKind;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionEntropy;

@Service
class EraSagaImpl implements EraSaga {

    private static final Logger log = LoggerFactory.getLogger(EraSagaImpl.class);

    private final GameRepository gameRepository;
    private final FutureEventCatalogPort futureEventCatalog;
    private final SessionEventPublisher eventPublisher;
    private final SagaHandoffPublisher sagaHandoffPublisher;
    private final EraSagaStateManager stateManager;
    private final SessionGameRulesPort gameRules;
    private final WeightedCardDealer cardDealer;
    private final ExecutionEntropy entropy;
    private final Clock clock;

    // The two ExecutionEntropy beans are conditional on opposite values of game.simulation.enabled,
    // so exactly one exists in any context.
    @SuppressWarnings("java:S9352")
    EraSagaImpl(
            GameRepository gameRepository,
            FutureEventCatalogPort futureEventCatalog,
            SessionEventPublisher eventPublisher,
            ApplicationEventPublisher applicationEventPublisher,
            EraSagaStateManager stateManager,
            SessionGameRulesPort gameRules,
            WeightedCardDealer cardDealer,
            ExecutionEntropy entropy,
            Clock clock) {
        this.gameRepository = gameRepository;
        this.futureEventCatalog = futureEventCatalog;
        this.eventPublisher = eventPublisher;
        this.sagaHandoffPublisher = new SagaHandoffPublisher(applicationEventPublisher);
        this.stateManager = stateManager;
        this.gameRules = gameRules;
        this.cardDealer = cardDealer;
        this.entropy = entropy;
        this.clock = clock;
    }

    @Override
    @Transactional(propagation = REQUIRES_NEW)
    public void start(UUID gameId, int eraNumber, List<UUID> playerIds, List<PendingCarryOverEvent> carryOverEvents) {
        stateManager.lock(gameId);

        // Locked after the era saga row, matching every ending path: last player standing can end the
        // game between the era-end decision that published EraStarted and this start.
        var game = gameRepository.findByIdWithLock(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
        if (game.eraCounter() >= eraNumber) {
            return;
        }
        stateManager.initRunning(gameId, eraNumber, playerIds);
        if (game.status() != GameStatus.IN_PROGRESS) {
            log.info("Era {} not started for game {} — game already over", eraNumber, gameId);
            stateManager.advanceTo(gameId, EraSagaStatus.COMPLETED);
            return;
        }

        try {
            var drawnIds = game.startEra(carryOverEvents.size(), gameRules.eventsPerEra(playerIds.size()));
            var freshDraw = toFreshFutureEvents(eraNumber, drawnIds, game.objectiveMarkRules() != null);
            game.recordDrawnEvents(freshDraw.eventIdToDrawnEvent());
            gameRepository.save(game);

            publishEventsDrawn(game, gameId, eraNumber, freshDraw.events(), carryOverEvents);
            if (game.objectiveMarkRules() != null) {
                return;
            }
            playerIds.forEach(playerId -> publishHandDealt(game, gameId, eraNumber, playerId));

            stateManager.advanceTo(gameId, EraSagaStatus.WAITING_HAND_SELECTION);
        } catch (InsufficientDeckException e) {
            log.warn("Deck exhausted for game {} era {} — ending game abnormally", gameId, eraNumber, e);
            stateManager.fail(gameId);
            game.endAbnormally();
            gameRepository.save(game);
            sagaHandoffPublisher.publish(
                    eventPublisher::publish,
                    DomainEventEnvelope.create(
                            game.id(),
                            Game.AGGREGATE_TYPE,
                            gameId,
                            DomainEventEnvelope.SCHEMA_VERSION_V1,
                            new GameEndedAbnormally(gameId, GameEndedAbnormally.Reason.DECK_EXHAUSTED),
                            clock));
        }
    }

    @ApplicationModuleListener
    @Transactional(propagation = REQUIRES_NEW)
    public void onOpening(OpeningReady opening) {
        var gameId = opening.gameId();
        var era = opening.eraNumber();
        stateManager.pendingOpening(gameId, era).ifPresent(state -> {
            var game = gameRepository.findByIdWithLock(gameId).orElseThrow(() -> new GameNotFoundException(gameId));
            if (game.status() == GameStatus.IN_PROGRESS
                    && game.eraCounter() == era
                    && game.objectiveMarkRules() != null) {
                state.playerIds().forEach(player -> publishHandDealt(game, gameId, era, player));
                stateManager.advanceTo(gameId, EraSagaStatus.WAITING_HAND_SELECTION);
            }
        });
    }

    private void publishEventsDrawn(
            Game game,
            UUID gameId,
            int eraNumber,
            List<EventsDrawn.FutureEvent> freshEvents,
            List<PendingCarryOverEvent> carryOverEvents) {
        var events = Stream.concat(freshEvents.stream(), toCarryOverFutureEvents(game, carryOverEvents).stream())
                .toList();
        var eventsDrawn = new EventsDrawn(gameId, eraNumber, events);
        sagaHandoffPublisher.publish(
                eventPublisher::publish,
                DomainEventEnvelope.create(
                        game.id(),
                        Game.AGGREGATE_TYPE,
                        gameId,
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        eventsDrawn,
                        clock));
    }

    /**
     * Mints a fresh, per-game-unique {@code eventId}/{@code outcomeId} for each drawn catalog card instead of
     * reusing the catalog's own fixed IDs (shared across every game).
     * Returns the resulting {@code eventId -> DrawnFutureEvent} mapping alongside the events so the
     * caller can record it on {@link Game} for later carry-over lookups.
     */
    private FreshDraw toFreshFutureEvents(int eraNumber, List<UUID> ids, boolean objective) {
        var eventIdToDrawnEvent = new HashMap<UUID, DrawnFutureEvent>();
        var events = futureEventCatalog.findByEventIds(ids).stream()
                .map(def -> {
                    var catalogEvent = EntropyCoordinate.none().era(eraNumber).subject(def.eventId());
                    var eventId = entropy.identity(IdentityKind.DRAWN_EVENT, catalogEvent);
                    var outcomeIds = IntStream.range(0, def.outcomes().size())
                            .mapToObj(index -> entropy.identity(IdentityKind.DRAWN_OUTCOME, catalogEvent.slot(index)))
                            .toList();
                    eventIdToDrawnEvent.put(eventId, new DrawnFutureEvent(def.eventId(), outcomeIds));
                    return toFutureEvent(eventId, outcomeIds, def, CarryOverState.FRESH, objective);
                })
                .toList();
        return new FreshDraw(events, Map.copyOf(eventIdToDrawnEvent));
    }

    private record FreshDraw(List<EventsDrawn.FutureEvent> events, Map<UUID, DrawnFutureEvent> eventIdToDrawnEvent) {}

    /**
     * A carried-over event republishes under the same {@code eventId} and the same {@code outcomeId}s it was
     * originally drawn with — never freshly minted ones. Timeline-service never re-drafts a carried-over event's
     * aggregate (its era-index entry is pre-inserted for the next era by {@code ResolveEraCommandHandler}/
     * {@code ParadoxResolutionSagaImpl}), so its outcome IDs never change after the first draft; republishing with
     * different IDs would make a subsequent action's {@code targetOutcomeId} pass game-service's own validation
     * but fail against timeline-service's actual aggregate.
     */
    private List<EventsDrawn.FutureEvent> toCarryOverFutureEvents(
            Game game, List<PendingCarryOverEvent> carryOverEvents) {
        Map<UUID, FutureEventDefinition> definitionsByCardId = futureEventCatalog
                .findByEventIds(carryOverEvents.stream()
                        .map(carryOverEvent ->
                                game.drawnEvent(carryOverEvent.eventId()).cardId())
                        .toList())
                .stream()
                .collect(Collectors.toMap(FutureEventDefinition::eventId, Function.identity()));
        return carryOverEvents.stream()
                .map(carryOverEvent -> {
                    var drawnEvent = game.drawnEvent(carryOverEvent.eventId());
                    return toFutureEvent(
                            carryOverEvent.eventId(),
                            drawnEvent.outcomeIds(),
                            definitionsByCardId.get(drawnEvent.cardId()),
                            carryOverEvent.carryOverState(),
                            game.objectiveMarkRules() != null);
                })
                .toList();
    }

    private EventsDrawn.FutureEvent toFutureEvent(
            UUID eventId,
            List<UUID> outcomeIds,
            FutureEventDefinition definition,
            CarryOverState carryOverState,
            boolean objective) {
        if (definition == null) {
            throw new IllegalStateException("Missing future event definition for carry-over event " + eventId);
        }
        var catalogOutcomes = definition.outcomes();
        var outcomes = IntStream.range(0, catalogOutcomes.size())
                .mapToObj(i -> new EventsDrawn.Outcome(
                        outcomeIds.get(i),
                        catalogOutcomes.get(i).description(),
                        catalogOutcomes.get(i).probability(),
                        objective ? i : null))
                .toList();
        if (!objective) {
            return new EventsDrawn.FutureEvent(eventId, definition.title(), outcomes, carryOverState);
        }
        return new EventsDrawn.FutureEvent(
                eventId,
                definition.title(),
                outcomes,
                carryOverState,
                definition.eventId(),
                definition.theme(),
                definition.successorThemes());
    }

    private void publishHandDealt(Game game, UUID gameId, int eraNumber, UUID playerId) {
        var dealtCards = cardDealer.deal(playerId, eraNumber, gameRules.cardsPerDeal(), game.actionMode());
        var cards = IntStream.range(0, dealtCards.size())
                .mapToObj(index -> {
                    var card = dealtCards.get(index);
                    return new HandDealt.CardInstance(card.cardInstanceId(), card.cardType(), card.grade(), index + 1);
                })
                .toList();
        var expiresAt = clock.instant().plus(Duration.ofSeconds(gameRules.handSelectionTimerSeconds()));
        var handDealt = new HandDealt(gameId, eraNumber, playerId, expiresAt, cards);
        sagaHandoffPublisher.publish(
                eventPublisher::publish,
                DomainEventEnvelope.create(
                        game.id(),
                        Game.AGGREGATE_TYPE,
                        gameId,
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        handDealt,
                        clock));
    }
}
