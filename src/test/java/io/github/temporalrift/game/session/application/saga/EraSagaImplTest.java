package io.github.temporalrift.game.session.application.saga;

import static io.github.temporalrift.game.session.domain.game.GameFixtures.resolvedGame;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNoException;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.session.application.dealing.WeightedCardDealer;
import io.github.temporalrift.game.session.domain.event.GameEndedAbnormally;
import io.github.temporalrift.game.session.domain.futureevent.FutureEventDefinition;
import io.github.temporalrift.game.session.domain.game.DrawnFutureEvent;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.session.domain.port.out.FutureEventCatalogPort;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.domain.event.EventsDrawn;
import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.event.OpeningReady;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.EventTheme;
import io.github.temporalrift.game.shared.domain.port.out.StubExecutionEntropy;

@ExtendWith(MockitoExtension.class)
class EraSagaImplTest {

    public static final int DECK_SIZE = 30;
    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final List<UUID> PLAYER_IDS = List.of(UUID.randomUUID(), UUID.randomUUID());
    static final int ERA_NUMBER = 1;
    static final int EVENTS_PER_ERA = 3;
    static final int CARDS_PER_HAND = 5;

    @Mock
    GameRepository gameRepository;

    @Mock
    FutureEventCatalogPort futureEventCatalog;

    @Mock
    SessionEventPublisher eventPublisher;

    @Mock
    EraSagaStateManager stateManager;

    @Mock
    SessionGameRulesPort gameRules;

    @Mock
    WeightedCardDealer cardDealer;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Spy
    Clock clock = Clock.systemUTC();

    EraSagaImpl eraSaga;

    @BeforeEach
    void defaultDeal() {
        eraSaga = new EraSagaImpl(
                gameRepository,
                futureEventCatalog,
                eventPublisher,
                applicationEventPublisher,
                stateManager,
                gameRules,
                cardDealer,
                StubExecutionEntropy.unpredictable(),
                clock);
        lenient().when(gameRules.cardsPerDeal()).thenReturn(7);
        lenient().when(gameRules.cardsPerHand()).thenReturn(CARDS_PER_HAND);
        lenient().when(gameRules.handSelectionTimerSeconds()).thenReturn(60);
        lenient()
                .when(cardDealer.deal(any(UUID.class), anyInt(), anyInt()))
                .thenAnswer(invocation -> IntStream.range(0, invocation.<Integer>getArgument(2))
                        .mapToObj(index -> new HandDealt.CardInstance(UUID.randomUUID(), CardType.PUSH))
                        .toList());
    }

    private void open(int era) {
        given(stateManager.pendingOpening(GAME_ID, era))
                .willReturn(Optional.of(new EraSagaState(GAME_ID, era, EraSagaStatus.RUNNING, PLAYER_IDS)));
        eraSaga.onOpening(new OpeningReady(GAME_ID, era));
    }

    @Test
    void openingForAnotherEraCannotDealCards() {
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        game.startEra(0, 1);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        open(2);

        then(cardDealer).shouldHaveNoInteractions();
        then(stateManager).should(never()).advanceTo(any(), any());
    }

    private static List<UUID> buildDeck(int size) {
        return new ArrayList<>(
                IntStream.range(0, size).mapToObj(i -> UUID.randomUUID()).toList());
    }

    private static FutureEventDefinition buildEventDef() {
        return buildEventDef(UUID.randomUUID());
    }

    private static FutureEventDefinition buildEventDef(UUID eventId) {
        return new FutureEventDefinition(
                eventId,
                "Test Event",
                EventTheme.CONFLICT,
                List.of(EventTheme.POLITICS, EventTheme.SURVIVAL),
                List.of(
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "Good", 40),
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "Bad", 40),
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "Neutral", 20)));
    }

    private static DomainEventEnvelope envelopeWithPayload(Class<?> payloadType) {
        return argThat(envelope -> payloadType.isInstance(envelope.payload()));
    }

    @Test
    @DisplayName("happy path — state waits for hand selections after events and deals")
    void start_happyPath_publishesEventsDrawnAndHandDealtThenWaitsForHandSelection() {
        // given
        var deck = buildDeck(DECK_SIZE);
        var game = new Game(GAME_ID, LOBBY_ID, deck);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);
        var catalogDefs = IntStream.range(0, EVENTS_PER_ERA)
                .mapToObj(i -> buildEventDef())
                .toList();
        given(futureEventCatalog.findByEventIds(any())).willReturn(catalogDefs);

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());
        then(eventPublisher).should(never()).publish(envelopeWithPayload(HandDealt.class));
        open(ERA_NUMBER);
        // then
        var ordered = inOrder(stateManager, eventPublisher);
        then(stateManager).should(ordered).initRunning(GAME_ID, ERA_NUMBER, PLAYER_IDS);
        then(eventPublisher).should(ordered).publish(envelopeWithPayload(EventsDrawn.class));
        then(eventPublisher).should(ordered, times(2)).publish(envelopeWithPayload(HandDealt.class));
        then(stateManager).should(ordered).advanceTo(GAME_ID, EraSagaStatus.WAITING_HAND_SELECTION);
    }

    @Test
    @DisplayName("the same catalog card drawn into two different games gets different eventIds and outcomeIds")
    void start_sameCatalogCardDrawnTwice_yieldsDifferentEventIdsAndOutcomeIds() {
        // given — a single fixed catalog card, drawn independently into two different games
        var cardId = UUID.randomUUID();
        var catalogDef = buildEventDef(cardId);
        given(gameRules.eventsPerEra(anyInt())).willReturn(1);
        given(futureEventCatalog.findByEventIds(any())).willReturn(List.of(catalogDef));

        var gameA = new Game(GAME_ID, LOBBY_ID, buildDeck(1));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(gameA));
        var captorA = ArgumentCaptor.<DomainEventEnvelope>captor();
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());
        then(eventPublisher).should(atLeastOnce()).publish(captorA.capture());
        var eventA = eventsDrawnFrom(captorA).events().getFirst();

        var gameBId = UUID.randomUUID();
        var gameB = new Game(gameBId, LOBBY_ID, buildDeck(1));
        given(gameRepository.findByIdWithLock(gameBId)).willReturn(Optional.of(gameB));
        var captorB = ArgumentCaptor.<DomainEventEnvelope>captor();
        eraSaga.start(gameBId, ERA_NUMBER, PLAYER_IDS, List.of());
        then(eventPublisher).should(atLeastOnce()).publish(captorB.capture());
        var eventB = eventsDrawnFrom(captorB).events().getFirst();

        // then
        assertThat(eventA.eventId()).isNotEqualTo(eventB.eventId());
        assertThat(eventA.catalogEventId()).isEqualTo(cardId);
        assertThat(eventA.outcomes())
                .extracting(EventsDrawn.Outcome::catalogOutcomeIndex)
                .containsExactly(0, 1, 2);
        assertThat(eventA.eventId()).isNotEqualTo(cardId);
        assertThat(eventB.eventId()).isNotEqualTo(cardId);
        var outcomeIdsA =
                eventA.outcomes().stream().map(EventsDrawn.Outcome::outcomeId).toList();
        var outcomeIdsB =
                eventB.outcomes().stream().map(EventsDrawn.Outcome::outcomeId).toList();
        assertThat(outcomeIdsA).doesNotContainAnyElementsOf(outcomeIdsB);
        var catalogOutcomeIds = catalogDef.outcomes().stream()
                .map(FutureEventDefinition.OutcomeDefinition::outcomeId)
                .toList();
        assertThat(outcomeIdsA).doesNotContainAnyElementsOf(catalogOutcomeIds);
    }

    @Test
    @DisplayName("fresh events drawn from cards with different printed distributions each start at their own weights")
    void start_cardsWithDistinctPrintedDistributions_publishEachCardsOwnWeights() {
        // given
        var favored = new FutureEventDefinition(
                UUID.randomUUID(),
                "Favored",
                EventTheme.CONFLICT,
                List.of(EventTheme.POLITICS, EventTheme.SURVIVAL),
                List.of(
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "A", 60),
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "B", 25),
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "C", 15)));
        var contested = new FutureEventDefinition(
                UUID.randomUUID(),
                "Contested",
                EventTheme.CONFLICT,
                List.of(EventTheme.POLITICS, EventTheme.SURVIVAL),
                List.of(
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "A", 42),
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "B", 42),
                        new FutureEventDefinition.OutcomeDefinition(UUID.randomUUID(), "C", 16)));
        given(gameRules.eventsPerEra(anyInt())).willReturn(2);
        given(futureEventCatalog.findByEventIds(any())).willReturn(List.of(favored, contested));
        given(gameRepository.findByIdWithLock(GAME_ID))
                .willReturn(Optional.of(new Game(GAME_ID, LOBBY_ID, buildDeck(2))));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        assertThat(eventsDrawnFrom(captor).events())
                .extracting(event -> event.outcomes().stream()
                        .map(EventsDrawn.Outcome::initialProbability)
                        .toList())
                .containsExactly(List.of(60, 25, 15), List.of(42, 42, 16));
    }

    @Test
    void objectiveDrawKeepsDeckOrderAndOriginalOutcomeCoordinatesOnCarryWithoutAMatch() {
        var deck = buildDeck(4);
        var game = new Game(GAME_ID, LOBBY_ID, deck);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(PLAYER_IDS.size())).willReturn(2);
        given(futureEventCatalog.findByEventIds(any()))
                .willAnswer(invocation -> invocation.<List<UUID>>getArgument(0).stream()
                        .map(EraSagaImplTest::buildEventDef)
                        .toList());
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
        eraSaga.start(GAME_ID, 1, PLAYER_IDS, List.of());
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var first = eventsDrawnFrom(captor).events();
        assertThat(first).extracting(EventsDrawn.FutureEvent::catalogEventId).containsExactly(deck.get(0), deck.get(1));
        var card = first.getFirst();
        assertThat(card.theme()).isEqualTo(EventTheme.CONFLICT);
        assertThat(card.successorThemes()).containsExactly(EventTheme.POLITICS, EventTheme.SURVIVAL);
        assertThat(card.outcomes())
                .extracting(EventsDrawn.Outcome::catalogOutcomeIndex)
                .containsExactly(0, 1, 2);
        assertThat(game.drawnEvent(card.eventId()).outcomeIds().get(1))
                .isEqualTo(card.outcomes().get(1).outcomeId());

        eraSaga.start(
                GAME_ID, 2, PLAYER_IDS, List.of(new PendingCarryOverEvent(card.eventId(), CarryOverState.STALLED)));
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var next = eventsDrawnFrom(captor).events();
        assertThat(next)
                .extracting(EventsDrawn.FutureEvent::catalogEventId)
                .containsExactly(deck.get(2), deck.getFirst());
        assertThat(next.getLast().eventId()).isEqualTo(card.eventId());
        assertThat(next.getLast().outcomes()).isEqualTo(card.outcomes());
        assertThat(next.getLast().successorThemes()).isEqualTo(card.successorThemes());
        assertThat(game.eventDeck()).containsExactly(deck.getLast());
    }

    private static EventsDrawn eventsDrawnFrom(ArgumentCaptor<DomainEventEnvelope> captor) {
        return captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof EventsDrawn)
                .map(e -> (EventsDrawn) e.payload())
                .reduce((first, second) -> second)
                .orElseThrow();
    }

    @Test
    @DisplayName("hand dealt carries correct player ID and card count")
    void start_happyPath_handDealtCarriesCorrectPlayerIdAndCardCount() {
        // given
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);
        given(futureEventCatalog.findByEventIds(any()))
                .willReturn(IntStream.range(0, EVENTS_PER_ERA)
                        .mapToObj(i -> buildEventDef())
                        .toList());

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());
        open(ERA_NUMBER);
        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());

        var handDealtEnvelopes = captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof HandDealt)
                .toList();
        assertThat(handDealtEnvelopes).hasSize(2);

        var hand1 = (HandDealt) handDealtEnvelopes.get(0).payload();
        var hand2 = (HandDealt) handDealtEnvelopes.get(1).payload();
        assertThat(List.of(hand1.playerId(), hand2.playerId())).containsExactlyInAnyOrderElementsOf(PLAYER_IDS);
        assertThat(hand1.cards()).hasSize(7);
        assertThat(hand1.requiredSelectionCount()).isEqualTo(CARDS_PER_HAND);
        assertThat(hand2.cards()).hasSize(7);
    }

    @Test
    @DisplayName("dealt hands never contain STABILIZE or DETONATE — reactive Paradox Resolution-only cards")
    void start_happyPath_neverDealsStabilizeOrDetonateIntoTheActionHand() {
        // given — a large hand size makes a regression (drawing either card by chance) astronomically unlikely
        var largeHandSize = 2000;
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);
        given(gameRules.cardsPerDeal()).willReturn(largeHandSize);
        given(futureEventCatalog.findByEventIds(any()))
                .willReturn(IntStream.range(0, EVENTS_PER_ERA)
                        .mapToObj(i -> buildEventDef())
                        .toList());
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());
        open(ERA_NUMBER);
        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var dealtCardTypes = captor.getAllValues().stream()
                .map(DomainEventEnvelope::payload)
                .filter(HandDealt.class::isInstance)
                .map(HandDealt.class::cast)
                .flatMap(hand -> hand.cards().stream())
                .map(HandDealt.CardInstance::cardType)
                .toList();
        assertThat(dealtCardTypes).isNotEmpty().doesNotContain(CardType.STABILIZE, CardType.DETONATE);
    }

    @Test
    @DisplayName("carry-over replaces a fresh draw without changing the cascade count")
    void start_withCarryOvers_drawsFewerFreshEventsAndPreservesTheirState() {
        // given — cascadedId and stalledId are the per-game eventIds these events were originally drawn with,
        // while cascadedCardId and stalledCardId are the catalog cards they came from, tracked separately on Game
        var cascadedId = UUID.randomUUID();
        var stalledId = UUID.randomUUID();
        var cascadedCardId = UUID.randomUUID();
        var stalledCardId = UUID.randomUUID();
        var cascadedOutcomeIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var stalledOutcomeIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var game = resolvedGame(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE), 1, 1, GameStatus.IN_PROGRESS);
        game.recordDrawnEvents(Map.of(
                cascadedId, new DrawnFutureEvent(cascadedCardId, cascadedOutcomeIds),
                stalledId, new DrawnFutureEvent(stalledCardId, stalledOutcomeIds)));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        // Keyed to the roster's size, so a saga passing any other count draws nothing and fails the deck assertion.
        given(gameRules.eventsPerEra(PLAYER_IDS.size())).willReturn(3);
        // drawn IDs come from the deck; carried-over cards are looked up by their catalog cardId
        given(futureEventCatalog.findByEventIds(
                        argThat(ids -> ids != null && !ids.contains(cascadedCardId) && !ids.contains(stalledCardId))))
                .willReturn(List.of(buildEventDef()));
        given(futureEventCatalog.findByEventIds(
                        argThat(ids -> ids != null && ids.contains(cascadedCardId) && ids.contains(stalledCardId))))
                .willReturn(List.of(buildEventDef(cascadedCardId), buildEventDef(stalledCardId)));

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        eraSaga.start(
                GAME_ID,
                ERA_NUMBER + 1,
                PLAYER_IDS,
                List.of(
                        new PendingCarryOverEvent(cascadedId, CarryOverState.CASCADED),
                        new PendingCarryOverEvent(stalledId, CarryOverState.STALLED)));

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var eventsDrawn = captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof EventsDrawn)
                .map(e -> (EventsDrawn) e.payload())
                .findFirst()
                .orElseThrow();

        assertThat(eventsDrawn.events()).hasSize(3);
        assertThat(eventsDrawn.events())
                .extracting(EventsDrawn.FutureEvent::carryOverState)
                .containsExactly(CarryOverState.FRESH, CarryOverState.CASCADED, CarryOverState.STALLED);
        var cascadedEvent = eventsDrawn.events().stream()
                .filter(e -> e.carryOverState() == CarryOverState.CASCADED)
                .findFirst()
                .orElseThrow();
        assertThat(cascadedEvent.eventId()).isEqualTo(cascadedId);
        assertThat(cascadedEvent.outcomes())
                .extracting(EventsDrawn.Outcome::outcomeId)
                .containsExactlyElementsOf(cascadedOutcomeIds);
        assertThat(game.eventDeck()).hasSize(DECK_SIZE - 1);
        assertThat(game.cascadedParadoxCounter()).isEqualTo(1);
    }

    @Test
    @DisplayName("insufficient deck — saga marked FAILED, GameEndedAbnormally published, no WAITING_ROUND_1")
    void start_insufficientDeck_marksFailedAndPublishesGameEndedAbnormally() {
        // given
        var game = new Game(GAME_ID, LOBBY_ID, List.of()); // empty deck
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());

        // then
        then(stateManager).should().fail(GAME_ID);
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_ABNORMALLY);
        then(gameRepository).should().save(game);
        then(eventPublisher).should().publish(envelopeWithPayload(GameEndedAbnormally.class));
        then(applicationEventPublisher)
                .should()
                .publishEvent(new GameEndedAbnormally(GAME_ID, GameEndedAbnormally.Reason.DECK_EXHAUSTED));
        then(stateManager).should(never()).advanceTo(any(), any());
    }

    @Test
    @DisplayName("game already over when the era starts - era saga completes, nothing is drawn or published")
    void start_gameAlreadyOver_completesWithoutDrawing() {
        // given
        var game = resolvedGame(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE), 0, 0, GameStatus.ENDED_BY_WIN);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());

        // then
        then(stateManager).should().advanceTo(GAME_ID, EraSagaStatus.COMPLETED);
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).shouldHaveNoInteractions();
        then(applicationEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("insufficient deck — does not rethrow exception")
    void start_insufficientDeck_doesNotRethrow() {
        // given
        var game = new Game(GAME_ID, LOBBY_ID, List.of());
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);

        // when / then — no exception expected
        assertThatNoException().isThrownBy(() -> eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of()));
    }

    @Test
    @DisplayName("happy path — EventsDrawn also published as typed Spring event for internal projections")
    void start_happyPath_publishesTypedEventsDrawn() {
        // given
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);
        given(futureEventCatalog.findByEventIds(any()))
                .willReturn(IntStream.range(0, EVENTS_PER_ERA)
                        .mapToObj(i -> buildEventDef())
                        .toList());
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());

        then(applicationEventPublisher).should().publishEvent(captor.capture());
        var eventsDrawn = captor.getAllValues().stream()
                .filter(EventsDrawn.class::isInstance)
                .map(EventsDrawn.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(eventsDrawn.gameId()).isEqualTo(GAME_ID);
        assertThat(eventsDrawn.eraNumber()).isEqualTo(ERA_NUMBER);
        assertThat(eventsDrawn.events()).isNotEmpty();
    }

    @Test
    @DisplayName("happy path — HandDealt also published as typed Spring event so the action module projects hands")
    void start_happyPath_publishesTypedHandDealtPerPlayer() {
        // given
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);
        given(futureEventCatalog.findByEventIds(any()))
                .willReturn(IntStream.range(0, EVENTS_PER_ERA)
                        .mapToObj(i -> buildEventDef())
                        .toList());
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());
        open(ERA_NUMBER);
        // then
        then(applicationEventPublisher).should(times(3)).publishEvent(captor.capture());
        var handsDealt = captor.getAllValues().stream()
                .filter(HandDealt.class::isInstance)
                .map(HandDealt.class::cast)
                .toList();
        assertThat(handsDealt).extracting(HandDealt::playerId).containsExactlyInAnyOrderElementsOf(PLAYER_IDS);
        assertThat(handsDealt).allSatisfy(hand -> assertThat(hand.cards()).hasSize(7));
    }

    @Test
    void repeatedEraStartDoesNotDealAgainButNextEraDoes() {
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(1);
        given(futureEventCatalog.findByEventIds(any())).willReturn(List.of(buildEventDef()));

        eraSaga.start(GAME_ID, 1, PLAYER_IDS, List.of());
        open(1);
        eraSaga.start(GAME_ID, 1, PLAYER_IDS, List.of());
        eraSaga.start(GAME_ID, 2, PLAYER_IDS, List.of());
        open(2);
        then(cardDealer).should(times(2)).deal(any(UUID.class), eq(1), eq(7));
        then(cardDealer).should(times(2)).deal(any(UUID.class), eq(2), eq(7));
        then(stateManager).should(times(1)).initRunning(GAME_ID, 1, PLAYER_IDS);
        assertThat(game.eraCounter()).isEqualTo(2);
    }

    @Test
    @DisplayName("state manager initRunning called before any event is published")
    void start_initRunningCalledFirst() {
        // given
        var game = new Game(GAME_ID, LOBBY_ID, buildDeck(DECK_SIZE));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.eventsPerEra(anyInt())).willReturn(EVENTS_PER_ERA);
        given(futureEventCatalog.findByEventIds(any()))
                .willReturn(IntStream.range(0, EVENTS_PER_ERA)
                        .mapToObj(i -> buildEventDef())
                        .toList());

        // when
        eraSaga.start(GAME_ID, ERA_NUMBER, PLAYER_IDS, List.of());

        // then
        var ordered = inOrder(stateManager, eventPublisher);
        then(stateManager).should(ordered).initRunning(any(), any(int.class), any());
        then(eventPublisher).should(ordered, atLeastOnce()).publish(any());
    }
}
