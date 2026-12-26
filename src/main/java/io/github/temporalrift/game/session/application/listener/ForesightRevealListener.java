package io.github.temporalrift.game.session.application.listener;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.foresight.ForesightReveal;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.lobby.LobbyNotFoundException;
import io.github.temporalrift.game.session.domain.port.out.ForesightRevealRepository;
import io.github.temporalrift.game.session.domain.port.out.FutureEventCatalogPort;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.shared.domain.event.ForesightPrepared;
import io.github.temporalrift.game.shared.domain.event.ForesightRevealed;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;

@Component
class ForesightRevealListener {

    private static final Logger log = LoggerFactory.getLogger(ForesightRevealListener.class);

    private final GameRepository gameRepository;
    private final LobbyRepository lobbyRepository;
    private final FutureEventCatalogPort catalog;
    private final ForesightRevealRepository reveals;
    private final SessionEventPublisher eventPublisher;
    private final SessionGameRulesPort gameRules;
    private final Clock clock;

    ForesightRevealListener(
            GameRepository gameRepository,
            LobbyRepository lobbyRepository,
            FutureEventCatalogPort catalog,
            ForesightRevealRepository reveals,
            SessionEventPublisher eventPublisher,
            SessionGameRulesPort gameRules,
            Clock clock) {
        this.gameRepository = gameRepository;
        this.lobbyRepository = lobbyRepository;
        this.catalog = catalog;
        this.reveals = reveals;
        this.eventPublisher = eventPublisher;
        this.gameRules = gameRules;
        this.clock = clock;
    }

    // REQUIRES_NEW: a Modulith application-module listener must not join the publisher's transaction,
    // and the reveal store write shares one transaction with the outbox publication below.
    @EventListener
    @Order(1)
    void prepare(ForesightPrepared event) {
        if (event.reservation() == null) {
            reveal(event.gameId(), event.eraNumber(), event.playerId());
        }
    }

    private void reveal(UUID gameId, int eraNumber, UUID viewer) {
        if (reveals.findByGameIdAndEraNumberAndPlayerId(gameId, eraNumber, viewer)
                .isPresent()) {
            return;
        }
        var game = gameRepository.findById(gameId).orElse(null);
        if (game == null) {
            log.info("Foresight reveal skipped for game {} — game not found", gameId);
            return;
        }
        if (game.eraCounter() != eraNumber) {
            log.info(
                    "Foresight reveal skipped for game {} — declaration for era {} arrived while era {} is active",
                    gameId,
                    eraNumber,
                    game.eraCounter());
            return;
        }
        // Read-only peek at the deck head: the deck is never consumed, reordered, or saved here.
        var previewIds = previewIds(game, eraNumber);
        var emptyReason = previewIds.isEmpty() ? emptyReason(game, eraNumber) : null;
        var stored = new ForesightReveal(gameId, eraNumber, viewer, eraNumber + 1, previewIds, emptyReason);
        if (!reveals.saveIfAbsent(stored)) {
            return;
        }
        eventPublisher.publish(DomainEventEnvelope.create(
                game.id(),
                Game.AGGREGATE_TYPE,
                gameId,
                DomainEventEnvelope.SCHEMA_VERSION_V1,
                new ForesightRevealed(
                        gameId, eraNumber, viewer, eraNumber + 1, revealedEvents(previewIds), emptyReason),
                clock));
    }

    private List<UUID> previewIds(Game game, int eraNumber) {
        if (eraNumber >= game.objectiveMarkRules().maxEras()) {
            return List.of();
        }
        // The table's size is fixed at start, so the lobby's players give the count every era of this game draws.
        int playerCount = lobbyRepository
                .findById(game.lobbyId())
                .orElseThrow(() -> new LobbyNotFoundException(game.lobbyId()))
                .currentPlayers()
                .size();
        var deck = game.eventDeck();
        return List.copyOf(deck.subList(0, Math.min(gameRules.eventsPerEra(playerCount), deck.size())));
    }

    private String emptyReason(Game game, int eraNumber) {
        if (eraNumber >= game.objectiveMarkRules().maxEras()) {
            return "final-era";
        }
        return "deck-exhausted";
    }

    private List<ForesightRevealed.RevealedEvent> revealedEvents(List<UUID> previewIds) {
        if (previewIds.isEmpty()) {
            return List.of();
        }
        return catalog.findByEventIds(previewIds).stream()
                .map(definition -> new ForesightRevealed.RevealedEvent(
                        definition.eventId(),
                        definition.title(),
                        IntStream.range(0, definition.outcomes().size())
                                .mapToObj(index -> {
                                    var outcome = definition.outcomes().get(index);
                                    return new ForesightRevealed.RevealedOutcome(
                                            outcome.outcomeId(), outcome.description(), outcome.probability(), index);
                                })
                                .toList()))
                .toList();
    }
}
