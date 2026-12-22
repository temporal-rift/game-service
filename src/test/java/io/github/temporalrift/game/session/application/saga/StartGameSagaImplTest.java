package io.github.temporalrift.game.session.application.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.session.domain.event.FactionsDrawn;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.DisconnectedPlayersException;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyNotFoundException;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.NotEnoughPlayersException;
import io.github.temporalrift.game.session.domain.lobby.NotLobbyHostException;
import io.github.temporalrift.game.session.domain.lobby.StartOutcome;
import io.github.temporalrift.game.session.domain.port.out.FutureEventCatalogPort;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.port.out.SessionVictoryRulesPort;
import io.github.temporalrift.game.session.domain.port.out.StandingsRulesPort;
import io.github.temporalrift.game.shared.domain.event.FactionAssigned;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.StubExecutionEntropy;

@ExtendWith(MockitoExtension.class)
class StartGameSagaImplTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID REQUESTING_PLAYER_ID = UUID.randomUUID();
    static final Instant JOINED_AT = Instant.parse("2026-01-01T00:00:00Z");
    static final List<UUID> CATALOG_IDS =
            IntStream.range(0, 30).mapToObj(i -> UUID.randomUUID()).toList();
    static final List<LobbyPlayer> TWO_PLAYERS = List.of(
            new LobbyPlayer(UUID.randomUUID(), "Alice", null, JOINED_AT, ConnectionStatus.CONNECTED),
            new LobbyPlayer(UUID.randomUUID(), "Bob", null, JOINED_AT, ConnectionStatus.CONNECTED));

    @Mock
    LobbyRepository lobbyRepository;

    @Mock
    GameRepository gameRepository;

    @Mock
    SessionEventPublisher eventPublisher;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    StartGameSagaStateManager stateManager;

    @Mock
    StartGameSagaCompensator compensator;

    @Mock
    FutureEventCatalogPort futureEventCatalog;

    @Mock
    SessionGameRulesPort gameRules;

    @Mock
    Lobby lobby;

    @Spy
    Clock clock = Clock.systemUTC();

    StartGameSagaImpl saga;

    private static DomainEventEnvelope envelopeWithPayload(Class<?> payloadType) {
        return argThat(envelope -> payloadType.isInstance(envelope.payload()));
    }

    @BeforeEach
    void setUp() {
        lenient().when(gameRules.actionMode()).thenReturn(ActionMode.SINGLE_SLOT);
        saga = new StartGameSagaImpl(
                lobbyRepository,
                gameRepository,
                eventPublisher,
                applicationEventPublisher,
                stateManager,
                compensator,
                futureEventCatalog,
                gameRules,
                StubExecutionEntropy.unpredictable(),
                Optional::empty,
                victoryRules,
                standingsRules,
                clock);
    }

    SessionVictoryRulesPort victoryRules = new SessionVictoryRulesPort() {
        @Override
        public boolean scoreTiebreak() {
            return true;
        }

        @Override
        public boolean normalVictory() {
            return true;
        }
    };

    StandingsRulesPort standingsRules = new StandingsRulesPort() {
        @Override
        public StandingsFormat format() {
            return StandingsFormat.TOTAL;
        }

        @Override
        public List<Integer> placementAwards() {
            return List.of(2, 1);
        }
    };

    @AfterEach
    void clearSynchronization() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("happy path — all events published in order, saga marked COMPLETED")
    void start_happyPath_publishesAllEventsInOrderAndCompletes() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);

        // when
        var result = saga.start(LOBBY_ID, REQUESTING_PLAYER_ID);

        // then
        assertThat(result).isEqualTo(GAME_ID);
        var ordered = inOrder(stateManager, eventPublisher);
        then(stateManager).should(ordered).initRunning(any(), eq(GAME_ID), eq(LOBBY_ID));
        then(eventPublisher).should(ordered, times(2)).publish(envelopeWithPayload(FactionAssigned.class));
        then(eventPublisher).should(ordered).publish(envelopeWithPayload(FactionsDrawn.class));
        then(eventPublisher).should(ordered).publish(envelopeWithPayload(GameStarted.class));
        then(eventPublisher).should(ordered).publish(envelopeWithPayload(EraStarted.class));
        then(stateManager).should(ordered).complete(GAME_ID);
        then(compensator).should(never()).compensate(any(), any(), any(), any());
    }

    @Test
    @DisplayName("faction assignment fails — compensate called with gameId/lobbyId, exception rethrown, "
            + "COMPLETED never saved")
    void start_factionAssignmentFails_compensatesAndRethrows() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        willThrow(new RuntimeException("duplicate faction")).given(lobby).assignFaction(any(), any());

        // when / then
        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));
        then(compensator).should().compensate(any(), eq(GAME_ID), eq(LOBBY_ID), any());
        then(stateManager).should(never()).complete(any());
    }

    @Test
    @DisplayName("compensate receives the same sagaId that was passed to initRunning for this attempt")
    void start_factionAssignmentFails_compensatesWithSameSagaIdAsInitRunning() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        willThrow(new RuntimeException("duplicate faction")).given(lobby).assignFaction(any(), any());

        // when
        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));

        // then
        var initRunningSagaId = ArgumentCaptor.forClass(UUID.class);
        var compensateSagaId = ArgumentCaptor.forClass(UUID.class);
        then(stateManager).should().initRunning(initRunningSagaId.capture(), eq(GAME_ID), eq(LOBBY_ID));
        then(compensator).should().compensate(compensateSagaId.capture(), eq(GAME_ID), eq(LOBBY_ID), any());
        assertThat(compensateSagaId.getValue()).isEqualTo(initRunningSagaId.getValue());
    }

    @Test
    @DisplayName("failure inside an active transaction — compensate is deferred until the transaction completes")
    void start_failureWithActiveTransaction_defersCompensateUntilAfterCompletion() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        willThrow(new RuntimeException("duplicate faction")).given(lobby).assignFaction(any(), any());
        TransactionSynchronizationManager.initSynchronization();

        // when
        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));

        // then — not yet: calling compensate() here would run its own REQUIRES_NEW transaction while
        // this (failed) transaction is still open, risking a block on locks it still holds
        then(compensator).shouldHaveNoInteractions();
        assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);

        // when the transaction actually finishes (rolls back)
        TransactionSynchronizationManager.getSynchronizations()
                .getFirst()
                .afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);

        // then
        then(compensator).should().compensate(any(), eq(GAME_ID), eq(LOBBY_ID), any());
    }

    @Test
    @DisplayName("player disconnects during saga — complete throws, compensate is called, COMPLETED not persisted")
    void start_playerDisconnectsDuringSaga_compensatesWhenCompleteFails() {
        // given — saga is RUNNING, disconnect listener marks CANCELLED before complete() runs
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);
        willThrow(new RuntimeException("cancelled")).given(stateManager).complete(any());

        // when / then
        assertThatExceptionOfType(RuntimeException.class).isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));
        then(stateManager).should().initRunning(any(), eq(GAME_ID), eq(LOBBY_ID));
        then(stateManager).should().complete(GAME_ID);
        then(compensator).should().compensate(any(), eq(GAME_ID), eq(LOBBY_ID), any());
    }

    @Test
    @DisplayName("happy path — EraStarted also published as typed Spring event for internal saga trigger")
    void start_happyPath_publishesTypedEraStartedForInternalRouting() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        saga.start(LOBBY_ID, REQUESTING_PLAYER_ID);

        // then
        then(applicationEventPublisher).should(times(4)).publishEvent(captor.capture());
        var eraStarted = captor.getAllValues().stream()
                .filter(EraStarted.class::isInstance)
                .map(EraStarted.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(eraStarted.gameId()).isEqualTo(GAME_ID);
        assertThat(eraStarted.eraNumber()).isEqualTo(1);
    }

    @Test
    @DisplayName("happy path — FactionAssigned also published as typed Spring event per player")
    void start_happyPath_publishesTypedFactionAssignedPerPlayer() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);
        var captor = ArgumentCaptor.forClass(Object.class);

        // when
        saga.start(LOBBY_ID, REQUESTING_PLAYER_ID);

        // then
        then(applicationEventPublisher).should(times(4)).publishEvent(captor.capture());
        var factionAssignedEvents = captor.getAllValues().stream()
                .filter(FactionAssigned.class::isInstance)
                .map(FactionAssigned.class::cast)
                .toList();
        assertThat(factionAssignedEvents)
                .hasSize(2)
                .allSatisfy(e -> assertThat(e.gameId()).isEqualTo(GAME_ID));
        assertThat(factionAssignedEvents.stream().map(FactionAssigned::playerId))
                .containsExactlyInAnyOrderElementsOf(
                        TWO_PLAYERS.stream().map(LobbyPlayer::playerId).toList());
    }

    @Test
    @DisplayName("happy path — GameStarted carries the named roster in seat order")
    void start_happyPath_gameStartedCarriesTheNamedRosterInSeatOrder() {
        given(gameRules.actionMode()).willReturn(ActionMode.TWO_SLOT);
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);
        var captor = ArgumentCaptor.forClass(DomainEventEnvelope.class);

        // when
        saga.start(LOBBY_ID, REQUESTING_PLAYER_ID);

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var gameStarted = captor.getAllValues().stream()
                .map(DomainEventEnvelope::payload)
                .filter(GameStarted.class::isInstance)
                .map(GameStarted.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(gameStarted.objectiveMarkRules().maxEras()).isEqualTo(5);
        assertThat(gameStarted.objectiveMarkRules().maxMarksPerEra()).isOne();
        assertThat(gameStarted.players())
                .containsExactlyElementsOf(TWO_PLAYERS.stream()
                        .map(player -> new GameStarted.Player(player.playerId(), player.playerName()))
                        .toList());
    }

    @Test
    @DisplayName("happy path — GameStarted carries the configured score-victory threshold")
    void start_happyPath_gameStartedCarriesTheConfiguredWinScoreThreshold() {
        // given
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);
        given(gameRules.winScoreThreshold()).willReturn(25);
        var captor = ArgumentCaptor.forClass(DomainEventEnvelope.class);

        // when
        saga.start(LOBBY_ID, REQUESTING_PLAYER_ID);

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var gameStarted = captor.getAllValues().stream()
                .map(DomainEventEnvelope::payload)
                .filter(GameStarted.class::isInstance)
                .map(GameStarted.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(gameStarted.victory())
                .isEqualTo(new GameStarted.VictoryRules(StandingsFormat.TOTAL, null, true, 25));
    }

    @Test
    @DisplayName("happy path — under era placement GameStarted names the awards and leaves out the threshold")
    void start_eraPlacement_gameStartedCarriesTheAwardsWithoutAThreshold() {
        // given
        victoryRules = new SessionVictoryRulesPort() {
            @Override
            public boolean scoreTiebreak() {
                return true;
            }

            @Override
            public boolean normalVictory() {
                return false;
            }
        };
        standingsRules = new StandingsRulesPort() {
            @Override
            public StandingsFormat format() {
                return StandingsFormat.ERA_PLACEMENT;
            }

            @Override
            public List<Integer> placementAwards() {
                return List.of(3, 1);
            }
        };
        setUp();
        stubStartableLobby();
        given(lobby.id()).willReturn(LOBBY_ID);
        given(lobby.currentPlayers()).willReturn(TWO_PLAYERS);
        given(futureEventCatalog.allEventIds()).willReturn(CATALOG_IDS);
        given(gameRules.winScoreThreshold()).willReturn(25);
        var captor = ArgumentCaptor.forClass(DomainEventEnvelope.class);

        // when
        saga.start(LOBBY_ID, REQUESTING_PLAYER_ID);

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var gameStarted = captor.getAllValues().stream()
                .map(DomainEventEnvelope::payload)
                .filter(GameStarted.class::isInstance)
                .map(GameStarted.class::cast)
                .findFirst()
                .orElseThrow();
        assertThat(gameStarted.victory())
                .isEqualTo(new GameStarted.VictoryRules(StandingsFormat.ERA_PLACEMENT, List.of(3, 1), false, null));
        // The game keeps the format it started with, so a later configuration change never reaches it.
        then(gameRepository).should().save(argThat(game -> game.standingsFormat() == StandingsFormat.ERA_PLACEMENT));
    }

    @Test
    @DisplayName("lobby not found — throws before saga state is initialized")
    void start_lobbyNotFound_throwsBeforeInitializingSagaState() {
        // given
        given(lobbyRepository.findByIdWithLock(LOBBY_ID)).willReturn(Optional.empty());

        // when / then
        assertThatExceptionOfType(LobbyNotFoundException.class)
                .isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));
        then(stateManager).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("not host — throws before saga state is initialized")
    void start_notHost_throwsBeforeInitializingSagaState() {
        // given
        stubLobbyStartOutcome(new StartOutcome.NotHost());

        // when / then
        assertThatExceptionOfType(NotLobbyHostException.class)
                .isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));
        then(stateManager).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("not enough players — throws before saga state is initialized")
    void start_notEnoughPlayers_throwsBeforeInitializingSagaState() {
        // given
        stubLobbyStartOutcome(new StartOutcome.NotEnoughPlayers(2, 3));

        // when / then
        assertThatExceptionOfType(NotEnoughPlayersException.class)
                .isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));
        then(stateManager).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("disconnected players — throws before saga state is initialized")
    void start_disconnectedPlayers_throwsBeforeInitializingSagaState() {
        // given
        stubLobbyStartOutcome(new StartOutcome.HasDisconnectedPlayers(List.of(UUID.randomUUID())));

        // when / then
        assertThatExceptionOfType(DisconnectedPlayersException.class)
                .isThrownBy(() -> saga.start(LOBBY_ID, REQUESTING_PLAYER_ID));
        then(stateManager).shouldHaveNoInteractions();
    }

    private void stubStartableLobby() {
        stubLobbyStartOutcome(new StartOutcome.GameStarted());
    }

    private void stubLobbyStartOutcome(StartOutcome startOutcome) {
        given(lobbyRepository.findByIdWithLock(LOBBY_ID)).willReturn(Optional.of(lobby));
        given(lobby.requestStart(REQUESTING_PLAYER_ID)).willReturn(startOutcome);
        given(lobby.gameId()).willReturn(GAME_ID);
    }
}
