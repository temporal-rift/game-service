package io.github.temporalrift.game.session.domain.game;

import static io.github.temporalrift.game.session.domain.game.GameFixtures.resolvedGame;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.model.CarryOverState;

class GameTest {

    static final int MAX_ERAS = 5;
    static final int MAX_CASCADED_PARADOXES = 3;
    static final int EVENTS_PER_ERA = 3;
    static final int NUMBER_OF_EVENTS = 30;
    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();

    @Test
    void replayCannotChangeAnOutcomeCoordinate() {
        var game = newGame();
        var id = UUID.randomUUID();
        var draw = new DrawnFutureEvent(
                UUID.randomUUID(), List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        var draws = Map.of(id, draw);
        game.recordDrawnEvents(draws);
        game.recordDrawnEvents(draws);
        var reordered =
                Map.of(id, new DrawnFutureEvent(draw.cardId(), draw.outcomeIds().reversed()));
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> game.recordDrawnEvents(reordered));
        assertThat(game.drawnEvent(id)).isEqualTo(draw);
        assertThat(game.objectiveMarkRules().maxEras()).isEqualTo(5);
        assertThat(game.objectiveMarkRules().maxMarksPerEra()).isOne();
    }

    Game newGame() {
        var eventIds = IntStream.range(0, NUMBER_OF_EVENTS)
                .mapToObj(ignored -> UUID.randomUUID())
                .toList();
        return new Game(UUID.randomUUID(), UUID.randomUUID(), new ArrayList<>(eventIds));
    }

    // --- reconstitute() ---

    @Test
    @DisplayName("Given all valid arguments, reconstitute returns a Game with those values")
    void reconstitute_happyPath_returnsGameWithExpectedState() {
        // given
        var id = UUID.randomUUID();
        var lobbyId = UUID.randomUUID();
        var eventIds = IntStream.range(0, NUMBER_OF_EVENTS)
                .mapToObj(i -> UUID.randomUUID())
                .toList();

        // when
        var game = resolvedGame(id, lobbyId, new ArrayList<>(eventIds), 2, 1, GameStatus.IN_PROGRESS);

        // then
        assertThat(game.id()).isEqualTo(id);
        assertThat(game.lobbyId()).isEqualTo(lobbyId);
        assertThat(game.eraCounter()).isEqualTo(2);
        assertThat(game.cascadedParadoxCounter()).isEqualTo(1);
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.eventDeck()).containsExactlyElementsOf(eventIds);
    }

    @Test
    @DisplayName("Given null id, reconstitute throws NullPointerException")
    void reconstitute_nullId_throws() {
        // given / when / then
        assertThatNullPointerException()
                .isThrownBy(
                        () -> resolvedGame(null, UUID.randomUUID(), new ArrayList<>(), 0, 0, GameStatus.IN_PROGRESS));
    }

    @Test
    @DisplayName("Given null lobbyId, reconstitute throws NullPointerException")
    void reconstitute_nullLobbyId_throws() {
        // given / when / then
        assertThatNullPointerException()
                .isThrownBy(
                        () -> resolvedGame(UUID.randomUUID(), null, new ArrayList<>(), 0, 0, GameStatus.IN_PROGRESS));
    }

    @Test
    @DisplayName("Given null eventDeck, reconstitute throws NullPointerException")
    void reconstitute_nullEventDeck_throws() {
        // given / when / then
        assertThatNullPointerException()
                .isThrownBy(
                        () -> resolvedGame(UUID.randomUUID(), UUID.randomUUID(), null, 0, 0, GameStatus.IN_PROGRESS));
    }

    @Test
    @DisplayName("Given null status, reconstitute throws NullPointerException")
    void reconstitute_nullStatus_throws() {
        // given / when / then
        assertThatNullPointerException()
                .isThrownBy(() -> resolvedGame(UUID.randomUUID(), UUID.randomUUID(), new ArrayList<>(), 0, 0, null));
    }

    // --- Constructor ---

    @Test
    void constructor_nullId_throws() {
        var lobbyId = UUID.randomUUID();
        var eventIds = new ArrayList<UUID>();
        assertThatNullPointerException().isThrownBy(() -> new Game(null, lobbyId, eventIds));
    }

    @Test
    void constructor_nullLobbyId_throws() {
        var id = UUID.randomUUID();
        var eventIds = new ArrayList<UUID>();
        assertThatNullPointerException().isThrownBy(() -> new Game(id, null, eventIds));
    }

    @Test
    void constructor_nullAvailableEventIds_throws() {
        var id = UUID.randomUUID();
        var lobbyId = UUID.randomUUID();
        assertThatNullPointerException().isThrownBy(() -> new Game(id, lobbyId, null));
    }

    @Test
    void constructor_initialStatusIsInProgress() {
        assertThat(newGame().status()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    // --- startEra() ---

    @Test
    void startEra_happyPath_returnsDrawnEvents() {
        assertThat(newGame().startEra(0, EVENTS_PER_ERA)).hasSize(EVENTS_PER_ERA);
    }

    @Test
    void startEra_removesDrawnEventsFromDeck() {
        var game = newGame();
        var before = game.eventDeck().size();
        game.startEra(0, EVENTS_PER_ERA);
        assertThat(game.eventDeck()).hasSize(before - EVENTS_PER_ERA);
    }

    @Test
    void startEra_withCarryOver_drawsFewerEvents() {
        assertThat(newGame().startEra(1, EVENTS_PER_ERA)).hasSize(EVENTS_PER_ERA - 1);
    }

    @Test
    void pendingCarryOvers_areDrainedOnceInRecordedOrderWithTheirState() {
        var game = newGame();
        var first = UUID.randomUUID();
        var second = UUID.randomUUID();

        var carryOvers = List.of(
                new PendingCarryOverEvent(first, CarryOverState.STALLED),
                new PendingCarryOverEvent(second, CarryOverState.CASCADED));
        game.recordPendingCarryOverEvents(carryOvers);

        assertThat(game.drainPendingCarryOverEvents()).containsExactlyElementsOf(carryOvers);
        assertThat(game.pendingCarryOverEvents()).isEmpty();
    }

    // --- recordDrawnEvents() / drawnEvent() ---

    @Test
    void recordDrawnEvents_thenDrawnEvent_returnsWhatWasRecorded() {
        var game = newGame();
        var eventId = UUID.randomUUID();
        var drawnEvent = new DrawnFutureEvent(UUID.randomUUID(), List.of(UUID.randomUUID(), UUID.randomUUID()));

        game.recordDrawnEvents(Map.of(eventId, drawnEvent));

        assertThat(game.drawnEvent(eventId)).isEqualTo(drawnEvent);
        assertThat(game.drawnEvents()).containsExactly(Map.entry(eventId, drawnEvent));
    }

    @Test
    void recordDrawnEvents_acrossTwoEras_mergesRatherThanReplaces() {
        var game = newGame();
        var firstEventId = UUID.randomUUID();
        var firstDrawn = new DrawnFutureEvent(UUID.randomUUID(), List.of(UUID.randomUUID()));
        var secondEventId = UUID.randomUUID();
        var secondDrawn = new DrawnFutureEvent(UUID.randomUUID(), List.of(UUID.randomUUID()));

        game.recordDrawnEvents(Map.of(firstEventId, firstDrawn));
        game.recordDrawnEvents(Map.of(secondEventId, secondDrawn));

        assertThat(game.drawnEvent(firstEventId)).isEqualTo(firstDrawn);
        assertThat(game.drawnEvent(secondEventId)).isEqualTo(secondDrawn);
    }

    @Test
    void drawnEvent_unrecordedEventId_throws() {
        var game = newGame();
        var eventId = UUID.randomUUID();
        assertThatExceptionOfType(IllegalStateException.class).isThrownBy(() -> game.drawnEvent(eventId));
    }

    @Test
    void startEra_incrementsEraCounter() {
        var game = newGame();
        game.startEra(0, EVENTS_PER_ERA);
        assertThat(game.eraCounter()).isEqualTo(1);
    }

    @Test
    void startEra_gameOver_throws() {
        var game = newGame();
        game.end();
        assertThatExceptionOfType(GameAlreadyOverException.class).isThrownBy(() -> game.startEra(0, EVENTS_PER_ERA));
    }

    @Test
    void startEra_notEnoughEvents_throws() {
        var game = new Game(UUID.randomUUID(), UUID.randomUUID(), new ArrayList<>());
        assertThatExceptionOfType(InsufficientDeckException.class).isThrownBy(() -> game.startEra(0, EVENTS_PER_ERA));
    }

    // --- recordCascadedParadoxesInRevealOrder() / collapsePending() ---

    @Test
    void recordCascadedParadoxesInRevealOrder_reportsTheThresholdCrossingWithoutEnding() {
        var game = resolvedGame(GAME_ID, LOBBY_ID, List.of(), 1, 1, GameStatus.IN_PROGRESS);

        var result = game.recordCascadedParadoxesInRevealOrder(
                List.of(UUID.randomUUID(), UUID.randomUUID()), MAX_CASCADED_PARADOXES);

        assertThat(result).isTrue();
        assertThat(game.cascadedParadoxCounter()).isEqualTo(MAX_CASCADED_PARADOXES);
        assertThat(game.collapsePending()).isTrue();
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("a re-cascading event does not advance the collapse counter a second time")
    void recordCascadedParadoxesInRevealOrder_reCascadingEventDoesNotCountAgain() {
        var game = newGame();
        var reCascadingEvent = UUID.randomUUID();

        game.recordCascadedParadoxesInRevealOrder(List.of(reCascadingEvent), MAX_CASCADED_PARADOXES);
        var secondEraResult =
                game.recordCascadedParadoxesInRevealOrder(List.of(reCascadingEvent), MAX_CASCADED_PARADOXES);

        assertThat(secondEraResult).isFalse();
        assertThat(game.cascadedParadoxCounter()).isEqualTo(1);
        assertThat(game.collapsePending()).isFalse();
    }

    @Test
    @DisplayName("only a third distinct event, not a repeat of an already-counted one, crosses the threshold")
    void recordCascadedParadoxesInRevealOrder_onlyDistinctEventsCrossThreshold() {
        var game = newGame();
        var reCascadingEvent = UUID.randomUUID();

        game.recordCascadedParadoxesInRevealOrder(List.of(reCascadingEvent), MAX_CASCADED_PARADOXES);
        game.recordCascadedParadoxesInRevealOrder(List.of(reCascadingEvent), MAX_CASCADED_PARADOXES);
        var secondDistinct =
                game.recordCascadedParadoxesInRevealOrder(List.of(UUID.randomUUID()), MAX_CASCADED_PARADOXES);
        var thirdDistinct =
                game.recordCascadedParadoxesInRevealOrder(List.of(UUID.randomUUID()), MAX_CASCADED_PARADOXES);

        assertThat(secondDistinct).isFalse();
        assertThat(thirdDistinct).isTrue();
        assertThat(game.cascadedParadoxCounter()).isEqualTo(MAX_CASCADED_PARADOXES);
    }

    @Test
    @DisplayName("a lowered threshold already met collapses on this era's cascade even if it's a repeat")
    void recordCascadedParadoxesInRevealOrder_thresholdAlreadyMetByRepeatsOnly_stillCollapses() {
        var repeatingEvent = UUID.randomUUID();
        var alreadyCascaded = Set.of(repeatingEvent, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(1, alreadyCascaded, false, List.of(), Map.of(), GameStatus.IN_PROGRESS));

        // No entry here is a first-time cascade (repeatingEvent is already counted), yet the distinct
        // count already exceeds MAX_CASCADED_PARADOXES from a mid-game rule decrease — the game must
        // still get a chance to collapse instead of running indefinitely.
        var result = game.recordCascadedParadoxesInRevealOrder(List.of(repeatingEvent), MAX_CASCADED_PARADOXES);

        assertThat(result).isTrue();
        assertThat(game.collapsePending()).isTrue();
    }

    @Test
    void recordCascadedParadoxesInRevealOrder_gameOver_throws() {
        var game = newGame();
        game.end();
        var eraCascadedEventIds = List.of(UUID.randomUUID());
        assertThatExceptionOfType(GameAlreadyOverException.class)
                .isThrownBy(
                        () -> game.recordCascadedParadoxesInRevealOrder(eraCascadedEventIds, MAX_CASCADED_PARADOXES));
    }

    @Test
    void recordCascadedParadoxesInRevealOrder_counterAlreadyBeyondThreshold_staysInProgressUntilExplicitCollapse() {
        var game = resolvedGame(
                GAME_ID, LOBBY_ID, new ArrayList<>(), 1, MAX_CASCADED_PARADOXES + 1, GameStatus.IN_PROGRESS);
        game.recordCascadedParadoxesInRevealOrder(List.of(UUID.randomUUID()), MAX_CASCADED_PARADOXES);
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    void collapsePending_defaultsToFalse() {
        var game = newGame();
        assertThat(game.collapsePending()).isFalse();
    }

    @Test
    @DisplayName("an era with no crossing cascade clears collapsePending")
    void collapsePending_clearsWhenAnEraHasNoCrossingCascade() {
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        2,
                        Set.of(UUID.randomUUID(), UUID.randomUUID()),
                        true,
                        List.of(),
                        Map.of(),
                        GameStatus.IN_PROGRESS));

        var result = game.recordCascadedParadoxesInRevealOrder(List.of(), MAX_CASCADED_PARADOXES);

        assertThat(result).isFalse();
        assertThat(game.collapsePending()).isFalse();
    }

    @Test
    void reconstitute_fromGameProgress_carriesCascadedEventIdsAndCollapsePending() {
        var cascadedEventIds = Set.of(UUID.randomUUID(), UUID.randomUUID());

        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(2, cascadedEventIds, true, List.of(), Map.of(), GameStatus.IN_PROGRESS));

        assertThat(game.cascadedEventIds()).isEqualTo(cascadedEventIds);
        assertThat(game.cascadedParadoxCounter()).isEqualTo(2);
        assertThat(game.collapsePending()).isTrue();
    }

    @Test
    void endByCollapse_transitionsInProgressToEndedByCollapse() {
        var game = newGame();
        game.endByCollapse();
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_COLLAPSE);
    }

    @Test
    void endByCollapse_gameAlreadyOver_throws() {
        var game = newGame();
        game.end();
        assertThatExceptionOfType(GameAlreadyOverException.class).isThrownBy(game::endByCollapse);
    }

    // --- endEra() ---

    @Test
    void endEra_fifthEra_statusBecomesEndedByStabilization() {
        var game = newGame();
        for (int i = 0; i < MAX_ERAS; i++) {
            game.startEra(0, EVENTS_PER_ERA);
        }
        game.endEra(MAX_ERAS);
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_STABILIZATION);
    }

    @Test
    void endEra_notFifthEra_statusRemainsInProgress() {
        var game = newGame();
        game.startEra(0, EVENTS_PER_ERA);
        game.endEra(MAX_ERAS);
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
    }

    @Test
    void endEra_gameOver_throws() {
        var game = newGame();
        game.end();
        assertThatExceptionOfType(GameAlreadyOverException.class).isThrownBy(() -> game.endEra(MAX_ERAS));
    }

    @Test
    void endEra_counterAlreadyBeyondMaxEras_stillEndsGame() {
        var game = resolvedGame(GAME_ID, LOBBY_ID, new ArrayList<>(), MAX_ERAS + 1, 0, GameStatus.IN_PROGRESS);
        game.endEra(MAX_ERAS);
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_STABILIZATION);
    }

    // --- end() ---

    @Test
    void end_statusBecomesEndedByWin() {
        var game = newGame();
        game.end();
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_WIN);
    }

    @Test
    void end_gameAlreadyOver_throws() {
        var game = newGame();
        game.end();
        assertThatExceptionOfType(GameAlreadyOverException.class).isThrownBy(game::end);
    }

    // --- endAbnormally() ---

    @Test
    void endAbnormally_statusBecomesEndedAbnormally() {
        var game = newGame();
        game.endAbnormally();
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_ABNORMALLY);
    }

    @Test
    void endAbnormally_gameAlreadyOver_blocksLaterEndings() {
        var game = newGame();
        game.endAbnormally();
        assertThatExceptionOfType(GameAlreadyOverException.class).isThrownBy(game::end);
        assertThatExceptionOfType(GameAlreadyOverException.class).isThrownBy(game::endAbnormally);
    }

    @Test
    void resolutionAppliedCoversTheMarkedEraAndEarlierOnes() {
        var game = new Game(UUID.randomUUID(), UUID.randomUUID(), List.of());

        assertThat(game.resolutionApplied(1)).isFalse();

        game.markResolutionApplied(2);
        game.markResolutionApplied(1);

        assertThat(game.resolutionApplied(1)).isTrue();
        assertThat(game.resolutionApplied(2)).isTrue();
        assertThat(game.resolutionApplied(3)).isFalse();
        assertThat(game.resolutionAppliedEra()).isEqualTo(2);
    }
}
