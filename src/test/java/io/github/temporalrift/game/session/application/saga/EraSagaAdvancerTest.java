package io.github.temporalrift.game.session.application.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.isA;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.session.domain.ending.StabilizationThresholds;
import io.github.temporalrift.game.session.domain.event.EraEnded;
import io.github.temporalrift.game.session.domain.event.EraFailed;
import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.session.domain.event.GameEndedAbnormally;
import io.github.temporalrift.game.session.domain.event.ResolutionStarted;
import io.github.temporalrift.game.session.domain.event.TimelineStabilized;
import io.github.temporalrift.game.session.domain.event.WinConditionMet;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameProgress;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.LobbyStatus;
import io.github.temporalrift.game.session.domain.port.out.EraSagaRepository;
import io.github.temporalrift.game.session.domain.port.out.EraSagaScoresUpdatedInboxRepository;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.port.out.SessionFactionObjectivePort;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.port.out.SessionVictoryRulesPort;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.session.domain.saga.PlayerReconnectSagaState;
import io.github.temporalrift.game.session.domain.saga.PlayerReconnectSagaStatus;
import io.github.temporalrift.game.shared.domain.event.EraPlaced;
import io.github.temporalrift.game.shared.domain.event.EraPlacementRequested;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;
import io.github.temporalrift.game.shared.domain.event.StartActionRoundRequested;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@ExtendWith(MockitoExtension.class)
class EraSagaAdvancerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final UUID PLAYER_3 = UUID.randomUUID();
    static final List<UUID> PLAYER_IDS = List.of(PLAYER_1, PLAYER_2);
    static final int MAX_ERAS = 5;
    static final int WIN_THRESHOLD = 20;
    static final StabilizationThresholds THRESHOLDS = new StabilizationThresholds(3, 2, true);

    @Mock
    EraSagaRepository eraSagaRepository;

    @Mock
    EraSagaScoresUpdatedInboxRepository scoresUpdatedInbox;

    @Mock
    GameRepository gameRepository;

    @Mock
    LobbyRepository lobbyRepository;

    @Mock
    SessionEventPublisher eventPublisher;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    SessionGameRulesPort gameRules;

    @Mock
    SessionFactionObjectivePort factionObjectives;

    @Mock
    TimelineCollapsePublisher collapsePublisher;

    @Mock
    PlayerReconnectSagaStateManager reconnectStates;

    @Mock
    PlayerReconnectTimerRegistry reconnectTimers;

    @Mock
    ActionRoundRequests actionRoundRequests;

    @Spy
    Clock clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);

    EraSagaAdvancer advancer;

    boolean scoreTiebreak;

    boolean normalVictory = true;

    @Mock
    ObjectiveLedgerRepository ledgers;

    @BeforeEach
    void setUp() {
        advancer = new EraSagaAdvancer(
                eraSagaRepository,
                scoresUpdatedInbox,
                gameRepository,
                lobbyRepository,
                eventPublisher,
                applicationEventPublisher,
                collapsePublisher,
                new AbandonmentEndingPublisher(eventPublisher, applicationEventPublisher, clock, ledgers),
                new PlayerAbandonmentProcessor(
                        reconnectStates, lobbyRepository, reconnectTimers, eventPublisher, clock),
                gameRules,
                factionObjectives,
                // Off unless a test switches it on, so simultaneous qualifiers share by default here.
                new SessionVictoryRulesPort() {
                    @Override
                    public boolean scoreTiebreak() {
                        return scoreTiebreak;
                    }

                    @Override
                    public boolean normalVictory() {
                        return normalVictory;
                    }
                },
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
                .thenReturn(Optional.of(
                        new Game(GAME_ID, LOBBY_ID, List.of(), StandingsFormat.TOTAL, ActionMode.TWO_SLOT)));
        lenient().when(lobbyRepository.findByIdWithLock(LOBBY_ID)).thenReturn(Optional.of(lobby()));
    }

    private Game objectiveGame() {
        var game = new Game(GAME_ID, LOBBY_ID, List.of(), StandingsFormat.ERA_PLACEMENT, ActionMode.TWO_SLOT);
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
    void objectiveModeIgnoresLegacyScoresLateFailureAndCollapse() {
        var game = objectiveGame();
        game.recordCascadedParadoxesInRevealOrder(List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()), 3);
        var carry = new PendingCarryOverEvent(UUID.randomUUID(), CarryOverState.STALLED);
        game.recordPendingCarryOverEvents(List.of(carry));
        var scores = new ScoresUpdated(
                GAME_ID, 1, List.of(new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 20, "LEGACY", 20)));
        assertThat(advancer.handleScoresUpdated(GAME_ID, scores)).isFalse();
        advancer.handleResolutionFailed(GAME_ID, 1);
        advancer.handleMarksBanked(banked());
        advancer.handleMarksBanked(banked());
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        then(applicationEventPublisher)
                .should()
                .publishEvent(new EraStarted(GAME_ID, 2, List.of(carry), List.of(PLAYER_1, PLAYER_2, PLAYER_3)));
        then(factionObjectives).shouldHaveNoInteractions();
        then(collapsePublisher).shouldHaveNoInteractions();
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
        advancer.handleMarksBanked(banked());
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_WIN);
        then(applicationEventPublisher)
                .should()
                .publishEvent(WinConditionMet.survivor(GAME_ID, PLAYER_1, Faction.PROPHETS.name(), 0));
    }

    @Test
    void noObjectiveContenderEndsWithoutWinner() {
        var game = objectiveGame();
        givenAbandoned(PLAYER_1, PLAYER_2, PLAYER_3);
        advancer.handleMarksBanked(banked());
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

    private void givenNoObjectivesMet(int eraNumber) {
        given(factionObjectives.evaluate(GAME_ID, eraNumber)).willReturn(List.of());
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
    void twoSlotSettlementAdvancesOnceAndRejectsLegacyMode() {
        givenMutableState(new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_1, PLAYER_IDS));
        var legacy = new Game(GAME_ID, LOBBY_ID, List.of());
        var twoSlot = new Game(GAME_ID, LOBBY_ID, List.of(), StandingsFormat.TOTAL, ActionMode.TWO_SLOT);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(legacy), Optional.of(twoSlot));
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

    // ─── handleScoresUpdated — win condition ─────────────────────────────────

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

    // ─── handleScoresUpdated — era progression ───────────────────────────────

    @Test
    @DisplayName("score meets threshold — saga COMPLETED, game ended by win, WinConditionMet published")
    void handleScoresUpdated_scoreAtThreshold_completesAndPublishesWinConditionMet() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates =
                List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "round-bonus", WIN_THRESHOLD));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(gameRepository).should().save(argThat(g -> g.status() == GameStatus.ENDED_BY_WIN));
        then(gameRepository).should().findByIdWithLock(GAME_ID);
        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.COMPLETED));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winType()).isEqualTo("SCORE_THRESHOLD");
        assertThat(winEvent.winConditions()).containsExactly("SCORE_THRESHOLD");
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("multiple players above threshold share victory — one WinConditionMet per qualifier")
    void handleScoresUpdated_multipleAboveThreshold_allQualifiersShareVictory() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "bonus", 22),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 3, "bonus", 25));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then — every qualifier belongs to the authoritative winner set
        then(eventPublisher).should(times(2)).publish(captor.capture());
        var winEvents = captor.getAllValues().stream()
                .map(DomainEventEnvelope::payload)
                .map(WinConditionMet.class::cast)
                .toList();
        assertThat(winEvents)
                .extracting(WinConditionMet::winnerId, WinConditionMet::winType, WinConditionMet::winConditions)
                .containsExactlyInAnyOrder(
                        tuple(PLAYER_1, "SCORE_THRESHOLD", List.of("SCORE_THRESHOLD")),
                        tuple(PLAYER_2, "SCORE_THRESHOLD", List.of("SCORE_THRESHOLD")));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("with the score tiebreak on, only the highest-scoring qualifier wins")
    void handleScoresUpdated_tiebreakOn_onlyTheHighestQualifierWins() {
        // given
        scoreTiebreak = true;
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "bonus", 22),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 3, "bonus", 25));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should(times(1)).publish(captor.capture());
        assertThat(captor.getAllValues())
                .extracting(DomainEventEnvelope::payload)
                .singleElement()
                .isInstanceOfSatisfying(WinConditionMet.class, win -> {
                    assertThat(win.winnerId()).isEqualTo(PLAYER_2);
                    assertThat(win.winType()).isEqualTo("SCORE_THRESHOLD");
                    assertThat(win.winConditions()).containsExactly("SCORE_THRESHOLD");
                });
    }

    @Test
    @DisplayName("faction-objective qualifier wins without reaching the score threshold")
    void handleScoresUpdated_objectiveQualifierBelowThreshold_winsWithObjectiveType() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(factionObjectives.evaluate(GAME_ID, 1))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.ERASERS, 4, 4, true),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 0, 3, false)));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.ERASERS, 3, "bonus", 10),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winnerId()).isEqualTo(PLAYER_1);
        assertThat(winEvent.finalScore()).isEqualTo(10);
        assertThat(winEvent.winType()).isEqualTo("FACTION_OBJECTIVE");
        assertThat(winEvent.winConditions()).containsExactly("FACTION_OBJECTIVE");
    }

    @Test
    @DisplayName("double qualifier reports both conditions with score winType")
    void handleScoresUpdated_doubleQualifier_reportsBothConditions() {
        // given — Prophet with 3 written resolutions and 24 points at the end of era 4
        var state = new EraSagaState(GAME_ID, 4, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(factionObjectives.evaluate(GAME_ID, 4))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 3, 3, true),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 0, 3, false)));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 4, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "bonus", 24),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8));
        var su = new ScoresUpdated(GAME_ID, 4, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winnerId()).isEqualTo(PLAYER_1);
        assertThat(winEvent.winType()).isEqualTo("SCORE_THRESHOLD");
        assertThat(winEvent.winConditions()).containsExactly("SCORE_THRESHOLD", "FACTION_OBJECTIVE");
    }

    @Test
    @DisplayName("tied double and threshold-only qualifiers keep their own conditions")
    void handleScoresUpdated_tiebreakOn_tiedWinnersKeepOwnConditions() {
        // given — same highest total, one meets both conditions, the other only the threshold
        scoreTiebreak = true;
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(factionObjectives.evaluate(GAME_ID, 1))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 3, 3, true),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 0, 3, false)));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "bonus", 24),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 3, "bonus", 24));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then — only the published winners carry winConditions, each with its own values
        then(eventPublisher).should(times(2)).publish(captor.capture());
        var winEvents = captor.getAllValues().stream()
                .map(DomainEventEnvelope::payload)
                .map(WinConditionMet.class::cast)
                .toList();
        assertThat(winEvents)
                .extracting(WinConditionMet::winnerId, WinConditionMet::winType, WinConditionMet::winConditions)
                .containsExactlyInAnyOrder(
                        tuple(PLAYER_1, "SCORE_THRESHOLD", List.of("SCORE_THRESHOLD", "FACTION_OBJECTIVE")),
                        tuple(PLAYER_2, "SCORE_THRESHOLD", List.of("SCORE_THRESHOLD")));
    }

    @Test
    @DisplayName("Activist meeting its objective with 18 points reports objective alone")
    void handleScoresUpdated_activistObjectiveWith18_reportsObjectiveAlone() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(factionObjectives.evaluate(GAME_ID, 1))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.ACTIVISTS, 3, 3, true),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 0, 3, false)));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.ACTIVISTS, 3, "bonus", 18),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winnerId()).isEqualTo(PLAYER_1);
        assertThat(winEvent.winType()).isEqualTo("FACTION_OBJECTIVE");
        assertThat(winEvent.winConditions()).containsExactly("FACTION_OBJECTIVE");
    }

    @Test
    @DisplayName("player with 21 points and no objective reports threshold alone")
    void handleScoresUpdated_threshold21WithoutObjective_reportsThresholdAlone() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "bonus", 21));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winType()).isEqualTo("SCORE_THRESHOLD");
        assertThat(winEvent.winConditions()).containsExactly("SCORE_THRESHOLD");
    }

    // ─── normal victory switched off ─────────────────────────────────────────

    private static Game gameAtEra(int eraNumber) {
        return Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), eraNumber, 0, GameStatus.IN_PROGRESS);
    }

    @Test
    @DisplayName("switch off — a score at the threshold does not end the game, the next era starts")
    void handleScoresUpdated_normalVictoryOff_thresholdDoesNotEndTheGame() {
        // given
        normalVictory = false;
        var state = new EraSagaState(GAME_ID, 3, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        var game = gameAtEra(3);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates =
                List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "round-bonus", WIN_THRESHOLD));

        // when
        advancer.handleScoresUpdated(GAME_ID, new ScoresUpdated(GAME_ID, 3, updates));

        // then
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
        then(eventPublisher).should().publish(envelopeWithPayload(EraEnded.class));
        then(eventPublisher).should().publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("switch off — a met faction objective does not end the game, the next era starts")
    void handleScoresUpdated_normalVictoryOff_objectiveDoesNotEndTheGame() {
        // given
        normalVictory = false;
        var state = new EraSagaState(GAME_ID, 3, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        var game = gameAtEra(3);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.ERASERS, 3, "bonus", 10),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8));

        // when
        advancer.handleScoresUpdated(GAME_ID, new ScoresUpdated(GAME_ID, 3, updates));

        // then
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
        then(eventPublisher).should().publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("switch off — the final era ends through stabilization even when a seat is past the threshold")
    void handleScoresUpdated_normalVictoryOff_finalEraEndsByStabilization() {
        // given
        normalVictory = false;
        var state = new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        givenNoObjectivesMet(MAX_ERAS);
        var game = gameAtEra(MAX_ERAS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "round-bonus", WIN_THRESHOLD + 6),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8));

        // when
        advancer.handleScoresUpdated(GAME_ID, new ScoresUpdated(GAME_ID, MAX_ERAS, updates));

        // then
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_STABILIZATION);
        then(eventPublisher).should().publish(envelopeWithPayload(TimelineStabilized.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
    }

    @Test
    @DisplayName("switch off — a collapse in the era still ends the game by collapse")
    void handleScoresUpdated_normalVictoryOff_collapseStillEndsTheGame() {
        // given
        normalVictory = false;
        var state = new EraSagaState(GAME_ID, 3, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var thirdCascadedEvent = UUID.randomUUID();
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        3,
                        Set.of(UUID.randomUUID(), UUID.randomUUID(), thirdCascadedEvent),
                        true,
                        List.of(new PendingCarryOverEvent(thirdCascadedEvent, CarryOverState.CASCADED)),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        3));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates =
                List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "round-bonus", WIN_THRESHOLD));

        // when
        advancer.handleScoresUpdated(GAME_ID, new ScoresUpdated(GAME_ID, 3, updates));

        // then
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_COLLAPSE);
        then(collapsePublisher).should().publishCollapse(game, 3);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
    }

    @Test
    @DisplayName("no winner and not final era — EraEnded and EraStarted published for next era")
    void handleScoresUpdated_noWinnerNotFinalEra_publishesEraEndedAndEraStarted() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var su = noWinnerScores();

        // when
        var advanced = advancer.handleScoresUpdated(GAME_ID, su);

        // then
        assertThat(advanced).isTrue();
        then(eventPublisher).should().publish(envelopeWithPayload(EraEnded.class));
        then(eventPublisher).should().publish(envelopeWithPayload(EraStarted.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(TimelineStabilized.class));
    }

    @Test
    @DisplayName("score meets threshold but a concurrent collapse already won the lock — no win events")
    void handleScoresUpdated_scoreAtThresholdButAlreadyCollapsed_completesWithoutWinEvents() {
        // given: a separate paradox-resolution saga collapsed this same game and committed before this
        // branch acquired findByIdWithLock's row lock -- mirrors the sibling no-winner-branch race below.
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 3, GameStatus.ENDED_BY_COLLAPSE);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates =
                List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "round-bonus", WIN_THRESHOLD));
        var su = new ScoresUpdated(GAME_ID, 1, updates);

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(gameRepository).should(never()).save(any());
        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.COMPLETED));
        then(eventPublisher).should(never()).publish(any());
        then(applicationEventPublisher).should(never()).publishEvent(any());
    }

    @Test
    @DisplayName("collapsed timeline — scores complete the saga without starting another era")
    void handleScoresUpdated_collapsedTimeline_completesWithoutPublishingEraEvents() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 3, GameStatus.ENDED_BY_COLLAPSE);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores());

        // then
        then(eraSagaRepository).should().save(state.withStatus(EraSagaStatus.COMPLETED));
        then(eventPublisher).should(never()).publish(any());
        then(applicationEventPublisher).should(never()).publishEvent(any());
    }

    @Test
    @DisplayName("same-era collapse and score qualifier — normal victory wins (collapse recorded first)")
    void handleScoresUpdated_collapseRecordedThenScored_victoryWins() {
        // given — the resolution consumer already recorded the third cascade and deferred;
        // scoring then yields a threshold qualifier for the same era.
        var state = new EraSagaState(GAME_ID, 3, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(3);
        var thirdCascadedEvent = UUID.randomUUID();
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        3,
                        Set.of(UUID.randomUUID(), UUID.randomUUID(), thirdCascadedEvent),
                        true,
                        List.of(new PendingCarryOverEvent(thirdCascadedEvent, CarryOverState.CASCADED)),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        3));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 8, "round-bonus", 24));
        var su = new ScoresUpdated(GAME_ID, 3, updates);

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then — victory regardless of collapse-first processing order
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_WIN);
        then(eventPublisher).should().publish(envelopeWithPayload(WinConditionMet.class));
        then(collapsePublisher).should(never()).publishCollapse(any(), anyInt());
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("same-era collapse and faction-objective qualifier — normal victory wins")
    void handleScoresUpdated_collapsePlusObjectiveQualifier_victoryWins() {
        // given — Eraser-style objective qualifier below the score threshold with the
        // collapse threshold also reached in the same era.
        var state = new EraSagaState(GAME_ID, 3, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(factionObjectives.evaluate(GAME_ID, 3))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.ERASERS, 4, 4, true),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 0, 3, false)));
        var thirdCascadedEvent = UUID.randomUUID();
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        3,
                        Set.of(UUID.randomUUID(), UUID.randomUUID(), thirdCascadedEvent),
                        true,
                        List.of(new PendingCarryOverEvent(thirdCascadedEvent, CarryOverState.CASCADED)),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        3));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.ERASERS, 3, "bonus", 16),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8));
        var su = new ScoresUpdated(GAME_ID, 3, updates);
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winType()).isEqualTo("FACTION_OBJECTIVE");
        then(collapsePublisher).should(never()).publishCollapse(any(), anyInt());
    }

    @Test
    @DisplayName("same-era collapse without qualifier — collapse ends the game")
    void handleScoresUpdated_collapseWithoutQualifier_collapseWins() {
        // given — third cascade recorded, scoring yields no qualifier.
        var state = new EraSagaState(GAME_ID, 3, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(3);
        var firstCascadedEvent = UUID.randomUUID();
        var thirdCascadedEvent = UUID.randomUUID();
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        3,
                        Set.of(UUID.randomUUID(), firstCascadedEvent, thirdCascadedEvent),
                        true,
                        List.of(
                                new PendingCarryOverEvent(firstCascadedEvent, CarryOverState.CASCADED),
                                new PendingCarryOverEvent(thirdCascadedEvent, CarryOverState.CASCADED)),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        3));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores(3));

        // then — single collapse decision, no victory and no next era
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_COLLAPSE);
        then(collapsePublisher).should().publishCollapse(game, 3);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(TimelineStabilized.class));
    }

    @Test
    @DisplayName(
            "no winner and not final era — EraStarted also published as typed Spring event for internal saga trigger")
    void handleScoresUpdated_noWinnerNotFinalEra_publishesTypedEraStartedForInternalRouting() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        givenNoObjectivesMet(1);
        var firstCascadedEvent = UUID.randomUUID();
        var secondCascadedEvent = UUID.randomUUID();
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        1,
                        Set.of(),
                        false,
                        List.of(
                                new PendingCarryOverEvent(firstCascadedEvent, CarryOverState.CASCADED),
                                new PendingCarryOverEvent(secondCascadedEvent, CarryOverState.CASCADED)),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        1));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores());

        // then
        verify(applicationEventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(EraStarted.class);
        var eraStarted = (EraStarted) captor.getValue();
        assertThat(eraStarted.gameId()).isEqualTo(GAME_ID);
        assertThat(eraStarted.eraNumber()).isEqualTo(2);
        assertThat(eraStarted.carryOverEvents())
                .containsExactly(
                        new PendingCarryOverEvent(firstCascadedEvent, CarryOverState.CASCADED),
                        new PendingCarryOverEvent(secondCascadedEvent, CarryOverState.CASCADED));
        assertThat(eraStarted.playerIds()).isEqualTo(PLAYER_IDS);
        assertThat(game.pendingCarryOverEvents()).isEmpty();
    }

    @Test
    @DisplayName("no winner on final era — TimelineStabilized published, no EraStarted")
    void handleScoresUpdated_noWinnerFinalEra_publishesTimelineStabilized() {
        // given
        var state = new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        givenNoObjectivesMet(MAX_ERAS);
        // eraCounter == maxEras so endEra() sets ENDED_BY_STABILIZATION
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), MAX_ERAS, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var su = noWinnerScores(MAX_ERAS);

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(envelopeWithPayload(TimelineStabilized.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraEnded.class));
    }

    @Test
    @DisplayName("final era with pending STALLED carry-overs — stabilization still ends the game without draining")
    void handleScoresUpdated_finalEraWithPendingStalled_doesNotDrain() {
        // given
        var state = new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        givenNoObjectivesMet(MAX_ERAS);
        var stalledId = UUID.randomUUID();
        var progress = new GameProgress(
                MAX_ERAS,
                Set.of(),
                false,
                List.of(new PendingCarryOverEvent(stalledId, CarryOverState.STALLED)),
                Map.of(),
                GameStatus.IN_PROGRESS,
                MAX_ERAS);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), progress);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores(MAX_ERAS));

        // then
        then(eventPublisher).should().publish(envelopeWithPayload(TimelineStabilized.class));
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
        assertThat(game.pendingCarryOverEvents())
                .containsExactly(new PendingCarryOverEvent(stalledId, CarryOverState.STALLED));
    }

    // ─── dual-publish ────────────────────────────────────────────────────────

    @Test
    @DisplayName("WinConditionMet — also published as typed Spring event for EndGameSaga trigger")
    void handleScoresUpdated_winCondition_dualPublishesWinConditionMet() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var updates =
                List.of(new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "round-bonus", WIN_THRESHOLD));
        var su = new ScoresUpdated(GAME_ID, 1, updates);
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        verify(applicationEventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(WinConditionMet.class);
        var event = (WinConditionMet) captor.getValue();
        assertThat(event.gameId()).isEqualTo(GAME_ID);
        assertThat(event.winnerId()).isEqualTo(PLAYER_1);
    }

    @Test
    @DisplayName("TimelineStabilized — also published as typed Spring event for EndGameSaga trigger")
    void handleScoresUpdated_finalEraStabilized_dualPublishesTimelineStabilized() {
        // given
        var state = new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        givenNoObjectivesMet(MAX_ERAS);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), MAX_ERAS, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores(MAX_ERAS));

        // then
        verify(applicationEventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue()).isInstanceOf(TimelineStabilized.class);
        var event = (TimelineStabilized) captor.getValue();
        assertThat(event.gameId()).isEqualTo(GAME_ID);
    }

    @Test
    @DisplayName("no winner and not final era — EraEnded relays before EraStarted's Kafka and in-process publishes")
    void handleScoresUpdated_noWinnerNotFinalEra_relaysEraEndedBeforeEraStartedOnBothPaths() {
        // given — EraEnded is Kafka-only (no in-process listener today) and EraStarted is dual-published
        // through the helper; this proves the required state-before-terminal-fact ordering holds
        // across both the Kafka relay and the in-process path, matching the helper's own kafka-then-internal
        // contract per call.
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        givenNoObjectivesMet(1);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores());

        // then
        var ordered = inOrder(eventPublisher, applicationEventPublisher);
        ordered.verify(eventPublisher).publish(envelopeWithPayload(EraEnded.class));
        ordered.verify(eventPublisher).publish(envelopeWithPayload(EraStarted.class));
        ordered.verify(applicationEventPublisher).publishEvent(isA(EraStarted.class));
    }

    // ─── handleResolutionFailed ──────────────────────────────────────────────

    @Test
    @DisplayName("TimelineStabilized — Weaver with a completed chain wins normally before stabilization")
    void handleScoresUpdated_stabilization_qualifiedWeaverWinsNormallyFirst() {
        // given — a Weaver holding a completed chain at the boundary satisfies the faction
        // objective, so normal victory fires and the stabilization branch is never reached
        var state = new EraSagaState(
                GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, List.of(PLAYER_1, PLAYER_2, PLAYER_3));
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), MAX_ERAS, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 3, 3, true)));

        var updates = List.of(
                new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 2, "bonus", 10),
                new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8),
                new ScoresUpdated.ScoreUpdate(PLAYER_3, Faction.ERASERS, 3, "bonus", 12));
        var su = new ScoresUpdated(GAME_ID, MAX_ERAS, updates);

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then — shared normal victory for the qualified Weaver, no stabilization facts
        then(eventPublisher).should().publish(captor.capture());
        var winEvent = (WinConditionMet) captor.getValue().payload();
        assertThat(winEvent.winnerId()).isEqualTo(PLAYER_2);
        assertThat(winEvent.winType()).isEqualTo("FACTION_OBJECTIVE");
        then(eventPublisher).should(never()).publish(envelopeWithPayload(TimelineStabilized.class));
    }

    @Test
    @DisplayName("TimelineStabilized — Weaver one link short of completion wins and reports its chain length")
    void handleScoresUpdated_stabilization_weaverOneLinkShortWins() {
        givenFinalEraWithoutQualifier();
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 2, 5, false),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 2, 3, false)));

        var stabilized = stabilizedFrom(noWinnerScores(MAX_ERAS));

        assertThat(stabilized.winners())
                .containsExactly(new TimelineStabilized.PlayerFactionResult(PLAYER_2, Faction.WEAVERS.name(), 2));
        assertThat(stabilized.losers())
                .containsExactly(new TimelineStabilized.PlayerFactionResult(PLAYER_1, Faction.PROPHETS.name(), null));
    }

    @Test
    @DisplayName("TimelineStabilized — Prophet with enough written resolutions wins over a higher score")
    void handleScoresUpdated_stabilization_qualifyingProphetWins() {
        givenFinalEraWithoutQualifier();
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 3, 5, false),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 1, 3, false)));
        var su = new ScoresUpdated(
                GAME_ID,
                MAX_ERAS,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 2, "bonus", 9),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 15)));

        var stabilized = stabilizedFrom(su);

        assertThat(stabilized.winners())
                .extracting(TimelineStabilized.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_1);
        assertThat(stabilized.losers())
                .extracting(TimelineStabilized.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_2);
    }

    @Test
    @DisplayName("TimelineStabilized — no qualifying Prophet or Weaver falls back to the highest score")
    void handleScoresUpdated_stabilization_noQualifier_highestScoreWins() {
        givenFinalEraWithoutQualifier();
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 2, 5, false),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 1, 3, false)));
        var su = new ScoresUpdated(
                GAME_ID,
                MAX_ERAS,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 2, "bonus", 9),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 15)));

        var stabilized = stabilizedFrom(su);

        assertThat(stabilized.winners())
                .containsExactly(new TimelineStabilized.PlayerFactionResult(PLAYER_2, Faction.WEAVERS.name(), null));
        assertThat(stabilized.losers())
                .extracting(TimelineStabilized.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_1);
    }

    @Test
    @DisplayName("era placement — the final era asks for its standings and ends nothing until they arrive")
    void handleScoresUpdated_eraPlacement_requestsPlacementAndWaits() {
        givenPlacementEra(new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS));
        givenAbandoned(PLAYER_3);

        advancer.handleScoresUpdated(GAME_ID, finalPlacementScores());

        then(applicationEventPublisher)
                .should()
                .publishEvent(new EraPlacementRequested(GAME_ID, MAX_ERAS, Set.of(PLAYER_3)));
        then(eraSagaRepository)
                .should()
                .save(new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_STANDINGS, PLAYER_IDS));
        then(eventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("TimelineStabilized — under era placement the most match points win once the standings arrive")
    void handleEraPlaced_stabilization_mostMatchPointsWin() {
        givenPlacementEra(new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_STANDINGS, PLAYER_IDS));
        given(scoresUpdatedInbox.find(GAME_ID, MAX_ERAS)).willReturn(Optional.of(finalPlacementScores()));
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        normalVictory = false;
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 2, 5, false),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 1, 3, false)));

        advancer.handleEraPlaced(placed(MAX_ERAS, new MatchPoints(5, 2), MatchPoints.of(1)));

        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
        then(eventPublisher).should().publish(captor.capture());
        var stabilized = (TimelineStabilized) captor.getValue().payload();
        assertThat(stabilized.winners())
                .extracting(TimelineStabilized.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_1);
        assertThat(stabilized.losers())
                .extracting(TimelineStabilized.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_2);
    }

    @Test
    @DisplayName("era placement — redelivered scores ask once, and a repeated answer ends the game once")
    void eraPlacement_redeliveriesPlaceAndPublishOnce() {
        givenMutableState(new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS));
        var game = placementGame(MAX_ERAS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var scores = finalPlacementScores();
        lenient().when(scoresUpdatedInbox.find(GAME_ID, MAX_ERAS)).thenReturn(Optional.of(scores));
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        normalVictory = false;
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS)).willReturn(List.of());

        advancer.handleScoresUpdated(GAME_ID, scores);
        advancer.handleScoresUpdated(GAME_ID, scores);
        var placed = placed(MAX_ERAS, MatchPoints.of(2), MatchPoints.of(1));
        advancer.handleEraPlaced(placed);
        advancer.handleEraPlaced(placed);

        then(applicationEventPublisher).should().publishEvent(new EraPlacementRequested(GAME_ID, MAX_ERAS, Set.of()));
        then(applicationEventPublisher).should().publishEvent(isA(TimelineStabilized.class));
        then(applicationEventPublisher).shouldHaveNoMoreInteractions();
        then(eventPublisher).should().publish(envelopeWithPayload(TimelineStabilized.class));
        then(eventPublisher).shouldHaveNoMoreInteractions();
    }

    @Test
    @DisplayName("era placement — an era whose every seat abandoned is placed before the game ends")
    void eraPlacement_allAbandoned_placesThenEnds() {
        givenMutableState(new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS));
        var game = placementGame(MAX_ERAS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findByIdWithLock(LOBBY_ID))
                .willAnswer(_ -> Optional.of(lobby(PLAYER_1, PLAYER_2, PLAYER_3)));
        var scores = finalPlacementScores();
        given(scoresUpdatedInbox.find(GAME_ID, MAX_ERAS)).willReturn(Optional.of(scores));

        advancer.handleScoresUpdated(GAME_ID, scores);
        then(eventPublisher).shouldHaveNoInteractions();
        advancer.handleEraPlaced(placed(MAX_ERAS, MatchPoints.ZERO, MatchPoints.ZERO));

        then(applicationEventPublisher)
                .should()
                .publishEvent(new EraPlacementRequested(GAME_ID, MAX_ERAS, Set.of(PLAYER_1, PLAYER_2, PLAYER_3)));
        then(eventPublisher).should().publish(envelopeWithPayload(GameEndedAbnormally.class));
        assertThat(game.status()).isNotEqualTo(GameStatus.IN_PROGRESS);
    }

    private static Game placementGame(int eraNumber) {
        return Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        eraNumber,
                        Set.of(),
                        false,
                        List.of(),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        eraNumber,
                        StandingsFormat.ERA_PLACEMENT));
    }

    private void givenPlacementEra(EraSagaState state) {
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(placementGame(state.eraNumber())));
    }

    private static ScoresUpdated finalPlacementScores() {
        return new ScoresUpdated(
                GAME_ID,
                MAX_ERAS,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 2, "bonus", 9),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 15)));
    }

    private static EraPlaced placed(int eraNumber, MatchPoints first, MatchPoints second) {
        return new EraPlaced(
                GAME_ID,
                eraNumber,
                List.of(
                        new EraPlaced.PlacedSeat(PLAYER_1, true, first),
                        new EraPlaced.PlacedSeat(PLAYER_2, true, second)));
    }

    private void givenFinalEraWithoutQualifier() {
        var state = new EraSagaState(GAME_ID, MAX_ERAS, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(gameRules.stabilizationThresholds()).willReturn(THRESHOLDS);
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), MAX_ERAS, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
    }

    @Test
    @DisplayName("scores that arrive before the era's resolution is recorded are kept and do not end the era")
    void handleScoresUpdated_resolutionNotYetApplied_defersWithoutEndingTheEra() {
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, List.of(PLAYER_1, PLAYER_2, PLAYER_3));
        var game = Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(1, Set.of(), false, List.of(), Map.of(), GameStatus.IN_PROGRESS, 0));
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        var scores = noWinnerScores(1);

        var advanced = advancer.handleScoresUpdated(GAME_ID, scores);

        assertThat(advanced).isFalse();
        then(scoresUpdatedInbox).should().save(scores);
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).shouldHaveNoInteractions();
    }

    private TimelineStabilized stabilizedFrom(ScoresUpdated su) {
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
        advancer.handleScoresUpdated(GAME_ID, su);
        then(eventPublisher).should().publish(captor.capture());
        return (TimelineStabilized) captor.getValue().payload();
    }

    // ─── helpers ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("saga not in WAITING_SCORES — handleScoresUpdated does nothing but still records the fact")
    void handleScoresUpdated_wrongStatus_ignoredButRecorded() {
        // given — RoundResolutionSettledApplicationEvent (round 3) hasn't yet set WAITING_SCORES when ScoresUpdated
        // arrives
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_ROUND_3, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var su = noWinnerScores();

        // when
        var advanced = advancer.handleScoresUpdated(GAME_ID, su);

        // then — no immediate transition, but the fact is durably recorded for EraSagaScoresUpdatedSweep
        assertThat(advanced).isFalse();
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
        then(scoresUpdatedInbox).should().save(su);
    }

    @Test
    @DisplayName("stale ScoresUpdated for an earlier era while saga waits on a later era — ignored")
    void handleScoresUpdated_staleEarlierEra_ignored() {
        // given — a delayed era-1 ScoresUpdated arrives while the saga is already WAITING_SCORES for
        // era 2; both share the same status, so eraNumber must also be checked to avoid applying era-1
        // totals to era 2
        var state = new EraSagaState(GAME_ID, 2, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var staleEraOneScores = noWinnerScores();

        // when
        var advanced = advancer.handleScoresUpdated(GAME_ID, staleEraOneScores);

        // then
        assertThat(advanced).isFalse();
        then(eraSagaRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
        then(scoresUpdatedInbox).should().save(staleEraOneScores);
    }

    @Test
    @DisplayName("resolution failed — saga marked FAILED, EraFailed and GameEndedAbnormally published")
    void handleResolutionFailed_inWaitingScores_marksFailedAndPublishesBothEvents() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.IN_PROGRESS);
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
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleResolutionFailed(GAME_ID, 1);

        // then
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(envelopeWithPayload(GameEndedAbnormally.class));
    }

    // --- abandonment ---

    private Game givenWaitingScores(int eraNumber) {
        var state = new EraSagaState(GAME_ID, eraNumber, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), eraNumber, 0, GameStatus.IN_PROGRESS);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        return game;
    }

    @Test
    @DisplayName("abandoned after reaching the threshold - no victory, the game continues")
    void handleScoresUpdated_abandonedAfterReachingThreshold_doesNotWin() {
        // given - PLAYER_1 banked the threshold before abandoning and scored nothing since
        var game = givenWaitingScores(1);
        givenAbandoned(PLAYER_1);
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        givenNoObjectivesMet(1);
        var su = new ScoresUpdated(
                GAME_ID,
                1,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 0, "none", WIN_THRESHOLD + 2),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8)));

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
        then(eventPublisher).should().publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("abandoned before reaching the threshold - crossing it later does not win")
    void handleScoresUpdated_abandonedThenCrossesThreshold_doesNotWin() {
        // given
        var game = givenWaitingScores(2);
        givenAbandoned(PLAYER_1);
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        givenNoObjectivesMet(2);
        var su = new ScoresUpdated(
                GAME_ID,
                2,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 6, "written", WIN_THRESHOLD + 1),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8)));

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
    }

    @Test
    @DisplayName("abandoned and connected players both at the threshold - only the connected player wins")
    void handleScoresUpdated_abandonedAndConnectedQualify_onlyConnectedWins() {
        // given
        var game = givenWaitingScores(1);
        givenAbandoned(PLAYER_1);
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(1);
        var su = new ScoresUpdated(
                GAME_ID,
                1,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 5, "bonus", 25),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 5, "bonus", 21)));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_WIN);
        then(eventPublisher).should().publish(captor.capture());
        assertThat(((WinConditionMet) captor.getValue().payload()).winnerId()).isEqualTo(PLAYER_2);
    }

    @Test
    @DisplayName("an abandoned player with a satisfied faction objective does not win")
    void handleScoresUpdated_abandonedObjectiveMet_doesNotWin() {
        // given
        givenWaitingScores(1);
        givenAbandoned(PLAYER_1);
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        given(gameRules.maxEras()).willReturn(MAX_ERAS);
        given(factionObjectives.evaluate(GAME_ID, 1))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 5, 5, true),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 0, 3, false)));

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores());

        // then
        then(eventPublisher).should(never()).publish(envelopeWithPayload(WinConditionMet.class));
        then(eventPublisher).should().publish(envelopeWithPayload(EraStarted.class));
    }

    @Test
    @DisplayName("TimelineStabilized - an abandoned qualifying Prophet loses and the rest are ranked")
    void handleScoresUpdated_stabilization_abandonedProphetLoses() {
        givenFinalEraWithoutQualifier();
        givenAbandoned(PLAYER_1);
        given(factionObjectives.evaluate(GAME_ID, MAX_ERAS))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_1, Faction.PROPHETS, 4, 5, false),
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.WEAVERS, 1, 3, false)));
        var su = new ScoresUpdated(
                GAME_ID,
                MAX_ERAS,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 2, "bonus", 19),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 15)));

        var stabilized = stabilizedFrom(su);

        assertThat(stabilized.winners())
                .containsExactly(new TimelineStabilized.PlayerFactionResult(PLAYER_2, Faction.WEAVERS.name(), null));
        assertThat(stabilized.losers())
                .containsExactly(new TimelineStabilized.PlayerFactionResult(PLAYER_1, Faction.PROPHETS.name(), null));
    }

    @Test
    @DisplayName("one contender left at the scoring boundary - last player standing wins with banked marks")
    void handleScoresUpdated_oneContenderLeft_endsByLastPlayerStanding() {
        // given - PLAYER_1 and PLAYER_3 abandoned while this era's scoring was in flight
        var game = givenWaitingScores(2);
        givenAbandoned(PLAYER_1, PLAYER_3);
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(2);
        var su = new ScoresUpdated(
                GAME_ID,
                2,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 3, "bonus", 18),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 2, "bonus", 9)));
        given(ledgers.findLedger(GAME_ID))
                .willReturn(Optional.of(new ObjectiveLedger(
                        List.of(new ObjectiveMarksBanked(GAME_ID, 2, List.of(new Mark(PLAYER_2, 1, 2)))))));
        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        assertThat(game.status()).isEqualTo(GameStatus.ENDED_BY_WIN);
        then(eraSagaRepository).should().save(argThat(s -> s.status() == EraSagaStatus.COMPLETED));
        var expected = WinConditionMet.survivor(GAME_ID, PLAYER_2, Faction.WEAVERS.name(), 2);
        then(eventPublisher).should().publish(argThat(envelope -> expected.equals(envelope.payload())));
        then(applicationEventPublisher).should().publishEvent(expected);
        then(eventPublisher).should(never()).publish(envelopeWithPayload(EraStarted.class));
        then(collapsePublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("the last contender meeting the threshold at the boundary wins by normal victory")
    void handleScoresUpdated_lastContenderQualifies_normalVictory() {
        // given
        givenWaitingScores(2);
        givenAbandoned(PLAYER_1, PLAYER_3);
        given(gameRules.winScoreThreshold()).willReturn(WIN_THRESHOLD);
        givenNoObjectivesMet(2);
        var su = new ScoresUpdated(
                GAME_ID,
                2,
                List.of(new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 5, "bonus", WIN_THRESHOLD)));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        advancer.handleScoresUpdated(GAME_ID, su);

        // then
        then(eventPublisher).should().publish(captor.capture());
        var win = (WinConditionMet) captor.getValue().payload();
        assertThat(win.winType()).isEqualTo("SCORE_THRESHOLD");
        assertThat(win.winConditions()).containsExactly("SCORE_THRESHOLD");
    }

    @Test
    @DisplayName("game already ended by last player standing - scores complete the saga with no events")
    void handleScoresUpdated_gameAlreadyWon_completesWithoutEvents() {
        // given
        var state = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, PLAYER_IDS);
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(state));
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));

        // when
        advancer.handleScoresUpdated(GAME_ID, noWinnerScores());

        // then
        then(eraSagaRepository).should().save(state.withStatus(EraSagaStatus.COMPLETED));
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).should(never()).publish(any());
    }

    private ScoresUpdated noWinnerScores() {
        return noWinnerScores(1);
    }

    private ScoresUpdated noWinnerScores(int eraNumber) {
        return new ScoresUpdated(
                GAME_ID,
                eraNumber,
                List.of(
                        new ScoresUpdated.ScoreUpdate(PLAYER_1, Faction.PROPHETS, 2, "bonus", 10),
                        new ScoresUpdated.ScoreUpdate(PLAYER_2, Faction.WEAVERS, 1, "bonus", 8)));
    }
}
