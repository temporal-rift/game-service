package io.github.temporalrift.game.session.application.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.LobbyStatus;
import io.github.temporalrift.game.session.domain.port.out.FactionRevealPort;
import io.github.temporalrift.game.session.domain.port.out.FinalScoreQueryPort;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.saga.EndGameTrigger;
import io.github.temporalrift.game.shared.domain.event.FactionRevealed;
import io.github.temporalrift.game.shared.domain.event.GameEnded;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@ExtendWith(MockitoExtension.class)
class EndGameSagaImplTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final List<UUID> PLAYER_IDS = List.of(PLAYER_1, PLAYER_2);

    @Mock
    GameRepository gameRepository;

    @Mock
    LobbyRepository lobbyRepository;

    @Mock
    SessionEventPublisher eventPublisher;

    @Mock
    FactionRevealPort factionRevealPort;

    @Mock
    EndGameSagaStateManager stateManager;

    @Mock
    FinalScoreQueryPort finalScoreQueryPort;

    @Mock
    ObjectiveLedgerRepository ledgers;

    @Test
    void abandonmentBeforeFirstSettlementStillReportsZeroMarksForEverySeat() {
        var game = new Game(GAME_ID, LOBBY_ID, List.of(), StandingsFormat.TOTAL, ActionMode.TWO_SLOT);
        game.endAbnormally();
        var roster = lobby();
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(roster));
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of())));
        saga.start(GAME_ID, EndGameTrigger.ALL_PLAYERS_ABANDONED);
        then(eventPublisher)
                .should()
                .publish(argThat(e -> e.payload() instanceof GameEnded ended
                        && ended.finalScores().size() == roster.currentPlayers().size()
                        && ended.finalScores().stream()
                                .allMatch(row -> row.objectiveMarks() == 0 && row.matchPoints() == null)));
        then(finalScoreQueryPort).shouldHaveNoInteractions();
    }

    @Spy
    Clock clock = Clock.systemUTC();

    @InjectMocks
    EndGameSagaImpl saga;

    // ─── WIN_CONDITION_MET ────────────────────────────────────────────────────

    @Test
    @DisplayName("WIN_CONDITION_MET trigger — game ends, GameEnded and FactionRevealed published")
    void start_winConditionMet_publishesGameEndedAndFactionRevealed() {
        // given: EraSagaAdvancer's winner branch already transitioned status to ENDED_BY_WIN and saved it
        // before WinConditionMet (and therefore this saga) was ever published -- IN_PROGRESS here would not
        // reproduce the real precondition this saga runs under, and this saga never mutates Game itself.
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());

        // when
        saga.start(GAME_ID, EndGameTrigger.WIN_CONDITION_MET, PLAYER_1);

        // then
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).should().publish(argThat(e -> e.payload() instanceof GameEnded));
        then(eventPublisher).should().publish(argThat(e -> e.payload() instanceof FactionRevealed));
        then(stateManager).should().complete(GAME_ID);
    }

    @Test
    @DisplayName("WIN_CONDITION_MET — GameEnded endReason is WIN_CONDITION_MET")
    void start_winConditionMet_endReasonIsCorrect() {
        // given
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        saga.start(GAME_ID, EndGameTrigger.WIN_CONDITION_MET, PLAYER_1);

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var gameEnded = captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof GameEnded)
                .map(e -> (GameEnded) e.payload())
                .findFirst()
                .orElseThrow();
        assertThat(gameEnded.endReason()).isEqualTo("WIN_CONDITION_MET");
    }

    // ─── TIMELINE_COLLAPSED ───────────────────────────────────────────────────

    @Test
    @DisplayName("TIMELINE_COLLAPSED trigger — game ends, GameEnded with TIMELINE_COLLAPSED reason")
    void start_timelineCollapsed_endReasonIsTimelineCollapsed() {
        // given: the collapse decision already transitioned status to ENDED_BY_COLLAPSE and saved it
        // before TimelineCollapsed (and therefore this saga) was ever published -- IN_PROGRESS here would
        // not reproduce the real precondition this saga runs under for this trigger.
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 3, GameStatus.ENDED_BY_COLLAPSE);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        saga.start(GAME_ID, EndGameTrigger.TIMELINE_COLLAPSED, PLAYER_1, PLAYER_2);

        // then
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var gameEnded = captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof GameEnded)
                .map(e -> (GameEnded) e.payload())
                .findFirst()
                .orElseThrow();
        assertThat(gameEnded.endReason()).isEqualTo("TIMELINE_COLLAPSED");
    }

    // ─── TIMELINE_STABILIZED ─────────────────────────────────────────────────

    @Test
    @DisplayName("TIMELINE_STABILIZED trigger — game ends, GameEnded with TIMELINE_STABILIZED reason")
    void start_timelineStabilized_endReasonIsTimelineStabilized() {
        // given: Game.endEra() already transitioned status to ENDED_BY_STABILIZATION and saved it before
        // TimelineStabilized (and therefore this saga) was ever published -- IN_PROGRESS here would not
        // reproduce the real precondition this saga runs under for this trigger.
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 5, 0, GameStatus.ENDED_BY_STABILIZATION);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        saga.start(GAME_ID, EndGameTrigger.TIMELINE_STABILIZED, PLAYER_1, PLAYER_2);

        // then
        then(gameRepository).should(never()).save(any());
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var gameEnded = captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof GameEnded)
                .map(e -> (GameEnded) e.payload())
                .findFirst()
                .orElseThrow();
        assertThat(gameEnded.endReason()).isEqualTo("TIMELINE_STABILIZED");
    }

    // ─── FactionRevealed ─────────────────────────────────────────────────────

    @Test
    @DisplayName("FactionRevealed contains all players with their factions")
    void start_factionRevealedContainsAllAssignments() {
        // given
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        // when
        saga.start(GAME_ID, EndGameTrigger.WIN_CONDITION_MET, PLAYER_1);

        // then
        then(eventPublisher).should(atLeastOnce()).publish(captor.capture());
        var factionRevealed = captor.getAllValues().stream()
                .filter(e -> e.payload() instanceof FactionRevealed)
                .map(e -> (FactionRevealed) e.payload())
                .findFirst()
                .orElseThrow();
        assertThat(factionRevealed.reveals())
                .extracting(FactionRevealed.PlayerFactionResult::playerId, FactionRevealed.PlayerFactionResult::faction)
                .containsExactlyInAnyOrder(
                        tuple(PLAYER_1, Faction.PROPHETS.name()), tuple(PLAYER_2, Faction.ERASERS.name()));
    }

    @Test
    @DisplayName("FactionRevealed is also applied synchronously in-transaction, not only published to Kafka")
    void start_appliesFactionRevealSynchronously() {
        // given
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());
        var captor = ArgumentCaptor.<FactionRevealed>captor();

        // when
        saga.start(GAME_ID, EndGameTrigger.WIN_CONDITION_MET, PLAYER_1);

        // then: the same payload handed to the Kafka outbox is also applied synchronously, so
        // the bonus award and visibility flip never depend on Modulith's async event dispatch
        then(factionRevealPort).should().reveal(captor.capture());
        assertThat(captor.getValue().reveals())
                .extracting(FactionRevealed.PlayerFactionResult::playerId, FactionRevealed.PlayerFactionResult::faction)
                .containsExactlyInAnyOrder(
                        tuple(PLAYER_1, Faction.PROPHETS.name()), tuple(PLAYER_2, Faction.ERASERS.name()));
    }

    @Test
    @DisplayName("faction reveal is applied before the final-score snapshot GameEnded publishes")
    void start_appliesFactionRevealBeforeSnapshottingFinalScores() {
        // given
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 1, 0, GameStatus.ENDED_BY_WIN);
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(List.of());

        // when
        saga.start(GAME_ID, EndGameTrigger.WIN_CONDITION_MET, PLAYER_1);

        // then: the unidentified-faction bonus reaches every consumer only through GameEnded.finalScores,
        // so reading the scores first would publish a snapshot permanently short by that bonus
        var inOrder = inOrder(factionRevealPort, finalScoreQueryPort);
        inOrder.verify(factionRevealPort).reveal(any());
        inOrder.verify(finalScoreQueryPort).getScores(GAME_ID);
    }

    // ─── idempotency ─────────────────────────────────────────────────────────

    @ParameterizedTest
    @EnumSource(EndGameTrigger.class)
    @DisplayName("already handled — start is a no-op regardless of trigger")
    void start_alreadyHandled_noOp(EndGameTrigger triggerType) {
        // given: claimIfAbsent returns false when a row for this gameId already exists
        given(stateManager.claimIfAbsent(any(), any(), any())).willReturn(false);

        // when
        saga.start(GAME_ID, triggerType, PLAYER_1, PLAYER_2);

        // then
        then(gameRepository).should(never()).findById(any());
        then(eventPublisher).should(never()).publish(any());
        then(factionRevealPort).should(never()).reveal(any());
        then(stateManager).should(never()).complete(any());
    }

    @Test
    void start_allPlayersAbandoned_retainsEveryFinalScoreAndRevealsFactions() {
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 2, 0, GameStatus.ENDED_ABNORMALLY);
        var scores = List.of(
                new GameEnded.PlayerScoreResult(PLAYER_1, "PROPHETS", 25),
                new GameEnded.PlayerScoreResult(PLAYER_2, "ERASERS", 9));
        given(stateManager.claimIfAbsent(GAME_ID, EndGameTrigger.ALL_PLAYERS_ABANDONED, List.of()))
                .willReturn(true);
        given(gameRepository.findById(GAME_ID)).willReturn(Optional.of(game));
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby()));
        given(finalScoreQueryPort.getScores(GAME_ID)).willReturn(scores);
        saga.start(GAME_ID, EndGameTrigger.ALL_PLAYERS_ABANDONED);
        then(eventPublisher)
                .should()
                .publish(argThat(envelope ->
                        new GameEnded(GAME_ID, "ALL_PLAYERS_ABANDONED", scores).equals(envelope.payload())));
        then(eventPublisher)
                .should()
                .publish(argThat(envelope -> envelope.payload() instanceof FactionRevealed reveal
                        && reveal.reveals().size() == 2));
        then(stateManager).should().complete(GAME_ID);
    }

    // ─── helpers ─────────────────────────────────────────────────────────────

    private Lobby lobby() {
        var players = List.of(
                new LobbyPlayer(PLAYER_1, "Alice", Faction.PROPHETS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(PLAYER_2, "Bob", Faction.ERASERS, Instant.EPOCH, ConnectionStatus.CONNECTED));
        var config = new LobbyConfig("JOINCODE", 2, 5, Clock.systemUTC());
        return Lobby.reconstitute(LOBBY_ID, GAME_ID, PLAYER_1, players, LobbyStatus.STARTED, config);
    }
}
