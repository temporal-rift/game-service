package io.github.temporalrift.game.session.application.saga;

import static io.github.temporalrift.game.session.domain.game.GameFixtures.resolvedGame;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.session.domain.event.EraEnded;
import io.github.temporalrift.game.session.domain.event.EraFailed;
import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.session.domain.event.GameEndedAbnormally;
import io.github.temporalrift.game.session.domain.event.ResolutionStarted;
import io.github.temporalrift.game.session.domain.event.WinConditionMet;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.LobbyStatus;
import io.github.temporalrift.game.session.domain.port.out.EraSagaRepository;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.session.domain.saga.PlayerReconnectSagaState;
import io.github.temporalrift.game.session.domain.saga.PlayerReconnectSagaStatus;
import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.event.StartActionRoundRequested;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@ExtendWith(MockitoExtension.class)
class EraSagaAdvancerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final UUID PLAYER_3 = UUID.randomUUID();
    static final List<UUID> PLAYER_IDS = List.of(PLAYER_1, PLAYER_2);

    @Mock
    EraSagaRepository eraSagaRepository;

    @Mock
    GameRepository gameRepository;

    @Mock
    LobbyRepository lobbyRepository;

    @Mock
    SessionEventPublisher eventPublisher;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    PlayerReconnectSagaStateManager reconnectStates;

    @Mock
    PlayerReconnectTimerRegistry reconnectTimers;

    @Mock
    ActionRoundRequests actionRoundRequests;

    @Spy
    Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    EraSagaAdvancer advancer;

    @Mock
    ObjectiveLedgerRepository ledgers;

    @BeforeEach
    void setUp() {
        advancer = new EraSagaAdvancer(
                eraSagaRepository,
                gameRepository,
                eventPublisher,
                applicationEventPublisher,
                new AbandonmentEndingPublisher(eventPublisher, applicationEventPublisher, clock, ledgers),
                new PlayerAbandonmentProcessor(
                        reconnectStates, lobbyRepository, reconnectTimers, eventPublisher, clock),
                actionRoundRequests,
                clock);
        lenient()
                .when(actionRoundRequests.open(any(), anyInt(), anyInt(), any()))
                .thenAnswer(inv -> new StartActionRoundRequested(
                        inv.getArgument(0),
                        inv.getArgument(1),
                        inv.getArgument(2),
                        inv.getArgument(3),
                        inv.getArgument(3)));
        lenient()
                .when(gameRepository.findById(GAME_ID))
                .thenReturn(Optional.of(new Game(GAME_ID, LOBBY_ID, List.of())));
        lenient().when(lobbyRepository.findByIdWithLock(LOBBY_ID)).thenReturn(Optional.of(lobby()));
    }

    private Game objectiveGame() {
        var game = new Game(GAME_ID, LOBBY_ID, List.of());
        game.startEra(0, 0);
        game.markResolutionApplied(1);
        givenMutableState(
                new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, List.of(PLAYER_1, PLAYER_2, PLAYER_3)));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        return game;
    }

    private static ObjectiveMarksBanked banked() {
        return new ObjectiveMarksBanked(
                GAME_ID, 1, List.of(new Mark(PLAYER_1, 0, 0), new Mark(PLAYER_2, 1, 1), new Mark(PLAYER_3, 0, 0)));
    }

    @Test
    void bankedMarksAdvanceOnceDespiteLateFailureAndCollapse() {
        var game = objectiveGame();
        game.recordCascadedParadoxesInRevealOrder(List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()), 3);
        var carry = new PendingCarryOverEvent(UUID.randomUUID(), CarryOverState.STALLED);
        game.recordPendingCarryOverEvents(List.of(carry));
        advancer.handleResolutionFailed(GAME_ID, 1);
        advancer.handleMarksBanked(new EraScored(banked(), 3));
        advancer.handleMarksBanked(new EraScored(banked(), 3));
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        then(applicationEventPublisher)
                .should()
                .publishEvent(new EraStarted(GAME_ID, 2, List.of(carry), List.of(PLAYER_1, PLAYER_2, PLAYER_3)));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1})
    void eraEndedExcludesEarlierCascades(int count) {
        var game = new Game(GAME_ID, LOBBY_ID, List.of());
        game.startEra(0, 0);
        game.recordCascadedParadoxesInRevealOrder(List.of(UUID.randomUUID()), 3);
        game.markResolutionApplied(1);
        game.endEra(5);
        game.startEra(0, 0);
        game.recordCascadedParadoxesInRevealOrder(count == 0 ? List.of() : List.of(UUID.randomUUID()), 3);
        game.markResolutionApplied(2);
        givenMutableState(new EraSagaState(GAME_ID, 2, EraSagaStatus.WAITING_SCORES, PLAYER_IDS));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var scored = new EraScored(new ObjectiveMarksBanked(GAME_ID, 2, banked().marks()), count);
        advancer.handleMarksBanked(scored);
        advancer.handleMarksBanked(scored);
        then(eventPublisher)
                .should()
                .publish(argThat(event -> new EraEnded(GAME_ID, 2, count, 3).equals(event.payload())));
        assertThat(game.cascadedParadoxCounter()).isEqualTo(count + 1);
    }

    @Test
    void graceExpiringExactlyAtDecisionExcludesTheLeader() {
        var game = objectiveGame();
        givenAbandoned(PLAYER_3);
        var expiry = new PlayerReconnectSagaState(
                UUID.randomUUID(), GAME_ID, PLAYER_2, PlayerReconnectSagaStatus.GRACE_PERIOD, clock.instant());
        given(reconnectStates.findGracePeriodsDueBy(GAME_ID, clock.instant())).willReturn(List.of(expiry));
        given(reconnectStates.tryAbandon(expiry.sagaId())).willReturn(true);
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of(banked()))));
        advancer.handleMarksBanked(new EraScored(banked(), 0));
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_WIN);
        then(applicationEventPublisher)
                .should()
                .publishEvent(WinConditionMet.survivor(GAME_ID, PLAYER_1, Faction.PROPHETS.name(), 0));
    }

    @Test
    void noObjectiveContenderEndsWithoutWinner() {
        var game = objectiveGame();
        givenAbandoned(PLAYER_1, PLAYER_2, PLAYER_3);
        advancer.handleMarksBanked(new EraScored(banked(), 0));
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_ABNORMALLY);
        then(applicationEventPublisher)
                .should()
                .publishEvent(new GameEndedAbnormally(GAME_ID, GameEndedAbnormally.Reason.ALL_PLAYERS_ABANDONED));
    }

    private static Lobby lobby(UUID... abandonedPlayerIds) {
        var players = List.of(
                new LobbyPlayer(PLAYER_1, "Alice", Faction.PROPHETS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(PLAYER_2, "Bob", Faction.WEAVERS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(PLAYER_3, "Carol", Faction.ERASERS, Instant.EPOCH, ConnectionStatus.CONNECTED));
        var lobby = Lobby.reconstitute(
                LOBBY_ID,
                GAME_ID,
                PLAYER_1,
                players,
                LobbyStatus.STARTED,
                new LobbyConfig("ABCD", 3, 5, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)));
        for (var playerId : abandonedPlayerIds) {
            lobby.markPlayerAbandoned(playerId);
        }
        return lobby;
    }

    private void givenAbandoned(UUID... playerIds) {
        given(lobbyRepository.findByIdWithLock(LOBBY_ID)).willReturn(Optional.of(lobby(playerIds)));
    }

    private void givenMutableState(EraSagaState initial) {
        var stored = new AtomicReference<>(initial);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willAnswer(_ -> Optional.of(stored.get()));
        Mockito.lenient().when(eraSagaRepository.save(any())).thenAnswer(invocation -> {
            var state = invocation.<EraSagaState>getArgument(0);
            stored.set(state);
            return state;
        });
    }

    @Test
    void settlementAdvancesOnceAndRejectsMissingGames() {
        givenMutableState(new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_1, PLAYER_IDS));
        given(gameRepository.findById(GAME_ID))
                .willReturn(Optional.empty(), Optional.of(new Game(GAME_ID, LOBBY_ID, List.of())));
        var settled = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 1);
        advancer.handleRoundSettled(settled);
        then(applicationEventPublisher).shouldHaveNoInteractions();
        advancer.handleRoundSettled(settled);
        advancer.handleRoundSettled(settled);
        then(applicationEventPublisher)
                .should()
                .publishEvent(new StartActionRoundRequested(GAME_ID, 1, 2, PLAYER_IDS, PLAYER_IDS));
        then(applicationEventPublisher).shouldHaveNoMoreInteractions();
    }

    @Test
    void lateBands_openRoundThreeOnce() {
        givenMutableState(new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_2, PLAYER_IDS));
        var settlement = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 2);
        advancer.handleRoundSettled(settlement);
        then(applicationEventPublisher).shouldHaveNoInteractions();
        advancer.handleBandsPublished(GAME_ID, 1);
        advancer.handleBandsPublished(GAME_ID, 1);
        advancer.handleRoundSettled(settlement);
        then(applicationEventPublisher)
                .should()
                .publishEvent(new StartActionRoundRequested(GAME_ID, 1, 3, PLAYER_IDS, PLAYER_IDS));
        then(applicationEventPublisher).shouldHaveNoMoreInteractions();
    }

    @Test
    void earlyBands_surviveStatusChangesAndOpenRoundThreeOnce() {
        givenMutableState(new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_2, PLAYER_IDS));
        advancer.handleBandsPublished(GAME_ID, 1);
        then(applicationEventPublisher).shouldHaveNoInteractions();
        advancer.handleRoundSettled(new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 2));
        then(applicationEventPublisher)
                .should()
                .publishEvent(new StartActionRoundRequested(GAME_ID, 1, 3, PLAYER_IDS, PLAYER_IDS));
        then(applicationEventPublisher).shouldHaveNoMoreInteractions();
    }

    @Test
    void staleEraFacts_doNotAdvanceCurrentEra() {
        givenMutableState(new EraSagaState(GAME_ID, 2, EraSagaStatus.WAITING_ROUND_2, PLAYER_IDS));
        advancer.handleBandsPublished(GAME_ID, 1);
        advancer.handleRoundSettled(new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 2));
        then(eraSagaRepository).should(never()).save(any());
        then(applicationEventPublisher).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @EnumSource(
            value = EraSagaStatus.class,
            names = {
                "RUNNING",
                "WAITING_HAND_SELECTION",
                "WAITING_DECLARATION",
                "WAITING_ROUND_1",
                "WAITING_ROUND_3",
                "WAITING_SCORES",
                "COMPLETED",
                "FAILED"
            })
    void bandsOutsideRoundTwoBarrier_doNotOpenRound(EraSagaStatus status) {
        givenMutableState(new EraSagaState(GAME_ID, 1, status, PLAYER_IDS));
        advancer.handleBandsPublished(GAME_ID, 1);
        then(eraSagaRepository).should(never()).save(any());
        then(applicationEventPublisher).shouldHaveNoInteractions();
    }

    // ─── handleRoundSettled ───────────────────────────────────────────────────

    private static DomainEventEnvelope envelopeWithPayload(Class<?> payloadType) {
        return argThat(envelope -> payloadType.isInstance(envelope.payload()));
    }

    @Test
    @DisplayName("round 1 settled in WAITING_ROUND_1 — advances to WAITING_ROUND_2, no ResolutionStarted")
    void handleRoundSettled_round1_advancesToWaitingRound2() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_1, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var arc = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 1);
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        advancer.handleRoundSettled(arc);

        // then
        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.WAITING_ROUND_2));
        verify(applicationEventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(StartActionRoundRequested.class);
        var event = (StartActionRoundRequested) captor.getValue();
        assertThat(event.gameId()).isEqualTo(GAME_ID);
        assertThat(event.eraNumber()).isEqualTo(1);
        assertThat(event.roundNumber()).isEqualTo(2);
        assertThat(event.playerIds()).isEqualTo(PLAYER_IDS);
        then(eventPublisher).should(never()).publish(any());
    }

    @Test
    @DisplayName("round 2 settled in WAITING_ROUND_2 — waits for authoritative bands")
    void handleRoundSettled_round2_waitsForBands() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_2, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var arc = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 2);
        advancer.handleRoundSettled(arc);

        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.WAITING_BANDS));
        then(applicationEventPublisher).shouldHaveNoInteractions();
        then(eventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("round 3 settled in WAITING_ROUND_3 — advances to WAITING_SCORES and publishes ResolutionStarted")
    void handleRoundSettled_round3_advancesToWaitingScoresAndPublishesResolutionStarted() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_3, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var arc = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 3);

        // when
        advancer.handleRoundSettled(arc);

        // then
        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.WAITING_SCORES));
        then(eventPublisher).should().publish(envelopeWithPayload(ResolutionStarted.class));
    }

    @Test
    @DisplayName("round 1 closed but saga in wrong state — no state change, no event")
    void handleRoundSettled_wrongState_ignored() {
        // given — saga is already WAITING_ROUND_2 but round 1 event arrives (duplicate/stale)
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_2, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var arc = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 1);

        // when
        advancer.handleRoundSettled(arc);

        // then
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
    }

    @Test
    @DisplayName("no saga state found — handleRoundSettled does nothing")
    void handleRoundSettled_noState_doesNothing() {
        // given
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.empty());
        var arc = new RoundResolutionSettledApplicationEvent(GAME_ID, 1, 1);

        // when
        advancer.handleRoundSettled(arc);

        // then
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
    }

    @Test
    void unrelatedMarksCannotFinishTheCurrentEra() {
        givenMutableState(new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS));
        advancer.handleMarksBanked(new EraScored(new ObjectiveMarksBanked(GAME_ID, 2, banked().marks()), 0));
        then(gameRepository).should(never()).save(any());
        then(applicationEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("resolution failed — saga marked FAILED, EraFailed and GameEndedAbnormally published")
    void handleResolutionFailed_inWaitingScores_marksFailedAndPublishesBothEvents() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = new Game(GAME_ID, LOBBY_ID, List.of());
        game.startEra(0, 0);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleResolutionFailed(GAME_ID, 1);

        // then
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_ABNORMALLY);
        then(gameRepository).should().save(game);
        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.FAILED));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
        then(eventPublisher).should(times(2)).publish(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(DomainEventEnvelope::payload)
                .containsExactly(
                        new EraFailed(GAME_ID, 1, "resolution-failed"),
                        new GameEndedAbnormally(GAME_ID, GameEndedAbnormally.Reason.RESOLUTION_FAILED));
        then(applicationEventPublisher)
                .should()
                .publishEvent(new GameEndedAbnormally(GAME_ID, GameEndedAbnormally.Reason.RESOLUTION_FAILED));
    }

    @Test
    @DisplayName("resolution failure for a stale era does not change the current saga")
    void handleResolutionFailed_staleEra_ignored() {
        // given
        var state = new EraSagaState(GAME_ID, 2, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));

        // when
        advancer.handleResolutionFailed(GAME_ID, 1);

        // then
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
    }

    @Test
    @DisplayName("resolution failure outside WAITING_SCORES does not change the saga")
    void handleResolutionFailed_wrongStatus_ignored() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_3, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));

        // when
        advancer.handleResolutionFailed(GAME_ID, 1);

        // then
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
    }

    @Test
    @DisplayName("resolution failure after the game already ended publishes no second ending")
    void handleResolutionFailed_gameAlreadyOver_noAbnormalEnding() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = resolvedGame(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleResolutionFailed(GAME_ID, 1);

        // then
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(envelopeWithPayload(GameEndedAbnormally.class));
    }
}
