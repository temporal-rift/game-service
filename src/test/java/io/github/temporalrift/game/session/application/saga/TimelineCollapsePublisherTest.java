package io.github.temporalrift.game.session.application.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.session.domain.event.TimelineCollapsed;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameProgress;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.LobbyStatus;
import io.github.temporalrift.game.session.domain.port.out.FinalScoreQueryPort;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.port.out.SessionFactionObjectivePort;
import io.github.temporalrift.game.session.domain.port.out.SessionVictoryRulesPort;
import io.github.temporalrift.game.shared.domain.event.GameEnded;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

@ExtendWith(MockitoExtension.class)
class TimelineCollapsePublisherTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final UUID PLAYER_3 = UUID.randomUUID();

    @Mock
    LobbyRepository lobbyRepository;

    @Mock
    FinalScoreQueryPort scoreQueryPort;

    @Mock
    SessionEventPublisher eventPublisher;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    SessionFactionObjectivePort factionObjectives;

    TimelineCollapsePublisher publisher;

    @BeforeEach
    void setUp() {
        publisher = new TimelineCollapsePublisher(
                lobbyRepository,
                scoreQueryPort,
                eventPublisher,
                applicationEventPublisher,
                factionObjectives,
                victoryRules(false),
                Clock.systemUTC());
    }

    private static SessionVictoryRulesPort victoryRules(boolean scoreTiebreak) {
        return new SessionVictoryRulesPort() {
            @Override
            public boolean scoreTiebreak() {
                return scoreTiebreak;
            }

            @Override
            public boolean normalVictory() {
                return true;
            }
        };
    }

    @Test
    @DisplayName("the highest scorer wins collapse whatever their faction")
    void publishCollapse_highestScorerWins() {
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 2, 3, GameStatus.IN_PROGRESS);
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(startedLobby()));
        given(scoreQueryPort.getScores(GAME_ID)).willReturn(scores(9, 4, 6));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        publisher.publishCollapse(game, 2);

        then(eventPublisher).should().publish(captor.capture());
        var collapsed = (TimelineCollapsed) captor.getValue().payload();
        assertThat(collapsed.eraNumber()).isEqualTo(2);
        assertThat(collapsed.winners())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_1);
        assertThat(collapsed.losers())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactlyInAnyOrder(PLAYER_2, PLAYER_3);
    }

    @Test
    @DisplayName("players tied on the highest score share the collapse win")
    void publishCollapse_tiedHighestScoresShare() {
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 3, 3, GameStatus.IN_PROGRESS);
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(startedLobby()));
        given(scoreQueryPort.getScores(GAME_ID)).willReturn(scores(-2, 5, 5));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        publisher.publishCollapse(game, 3);

        then(eventPublisher).should().publish(captor.capture());
        var collapsed = (TimelineCollapsed) captor.getValue().payload();
        assertThat(collapsed.winners())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactlyInAnyOrder(PLAYER_2, PLAYER_3);
        assertThat(collapsed.losers())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_1);
    }

    @Test
    @DisplayName("with the score tiebreak on, tied leaders are separated by the collapse era's objective progress")
    void publishCollapse_tiebreakOn_mostProgressWins() {
        var tiebreakPublisher = new TimelineCollapsePublisher(
                lobbyRepository,
                scoreQueryPort,
                eventPublisher,
                applicationEventPublisher,
                factionObjectives,
                victoryRules(true),
                Clock.systemUTC());
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 3, 3, GameStatus.IN_PROGRESS);
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(startedLobby()));
        given(scoreQueryPort.getScores(GAME_ID)).willReturn(scores(-2, 5, 5));
        given(factionObjectives.evaluate(GAME_ID, 3))
                .willReturn(List.of(
                        new SessionFactionObjectivePort.ObjectiveProgress(PLAYER_2, Faction.ACTIVISTS, 1, 4, false),
                        new SessionFactionObjectivePort.ObjectiveProgress(
                                PLAYER_3, Faction.REVISIONISTS, 2, 5, false)));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        tiebreakPublisher.publishCollapse(game, 3);

        then(eventPublisher).should().publish(captor.capture());
        var collapsed = (TimelineCollapsed) captor.getValue().payload();
        assertThat(collapsed.winners())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_3);
    }

    @Test
    @DisplayName("an abandoned leader loses collapse to the highest-scoring remaining player")
    void publishCollapse_abandonedLeaderLoses() {
        var game = Game.reconstitute(GAME_ID, LOBBY_ID, List.of(), 2, 3, GameStatus.IN_PROGRESS);
        var lobby = startedLobby();
        lobby.markPlayerAbandoned(PLAYER_1);
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby));
        given(scoreQueryPort.getScores(GAME_ID)).willReturn(scores(12, 4, 6));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        publisher.publishCollapse(game, 2);

        then(eventPublisher).should().publish(captor.capture());
        var collapsed = (TimelineCollapsed) captor.getValue().payload();
        assertThat(collapsed.winners())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_3);
        assertThat(collapsed.losers())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactlyInAnyOrder(PLAYER_1, PLAYER_2);
    }

    @Test
    @DisplayName("under era placement the most match points win collapse, ties share, and score does not separate them")
    void publishCollapse_eraPlacement_mostMatchPointsWinTiesShare() {
        var game = placementGame();
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(startedLobby()));
        given(scoreQueryPort.getScores(GAME_ID))
                .willReturn(placedScores(3, new MatchPoints(5, 2), 9, new MatchPoints(5, 2), 20, MatchPoints.of(1)));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        publisher.publishCollapse(game, 2);

        then(eventPublisher).should().publish(captor.capture());
        var collapsed = (TimelineCollapsed) captor.getValue().payload();
        assertThat(collapsed.winners())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactlyInAnyOrder(PLAYER_1, PLAYER_2);
    }

    @Test
    @DisplayName("under era placement an abandoned seat never wins collapse")
    void publishCollapse_eraPlacement_abandonedLeaderLoses() {
        var game = placementGame();
        var lobby = startedLobby();
        lobby.markPlayerAbandoned(PLAYER_1);
        given(lobbyRepository.findById(LOBBY_ID)).willReturn(Optional.of(lobby));
        given(scoreQueryPort.getScores(GAME_ID))
                .willReturn(placedScores(12, MatchPoints.of(4), 4, MatchPoints.of(1), 6, MatchPoints.of(2)));
        var captor = ArgumentCaptor.<DomainEventEnvelope>captor();

        publisher.publishCollapse(game, 2);

        then(eventPublisher).should().publish(captor.capture());
        var collapsed = (TimelineCollapsed) captor.getValue().payload();
        assertThat(collapsed.winners())
                .extracting(TimelineCollapsed.PlayerFactionResult::playerId)
                .containsExactly(PLAYER_3);
    }

    private static Game placementGame() {
        return Game.reconstitute(
                GAME_ID,
                LOBBY_ID,
                List.of(),
                new GameProgress(
                        2,
                        Set.of(),
                        true,
                        List.of(),
                        Map.of(),
                        GameStatus.IN_PROGRESS,
                        2,
                        StandingsFormat.ERA_PLACEMENT));
    }

    private static List<GameEnded.PlayerScoreResult> placedScores(
            int eraser,
            MatchPoints eraserPoints,
            int activist,
            MatchPoints activistPoints,
            int revisionist,
            MatchPoints revisionistPoints) {
        return List.of(
                new GameEnded.PlayerScoreResult(PLAYER_1, Faction.ERASERS.name(), eraser, eraserPoints),
                new GameEnded.PlayerScoreResult(PLAYER_2, Faction.ACTIVISTS.name(), activist, activistPoints),
                new GameEnded.PlayerScoreResult(PLAYER_3, Faction.REVISIONISTS.name(), revisionist, revisionistPoints));
    }

    private static List<GameEnded.PlayerScoreResult> scores(int eraser, int activist, int revisionist) {
        return List.of(
                new GameEnded.PlayerScoreResult(PLAYER_1, Faction.ERASERS.name(), eraser),
                new GameEnded.PlayerScoreResult(PLAYER_2, Faction.ACTIVISTS.name(), activist),
                new GameEnded.PlayerScoreResult(PLAYER_3, Faction.REVISIONISTS.name(), revisionist));
    }

    private static Lobby startedLobby() {
        var players = List.of(
                new LobbyPlayer(PLAYER_1, "P1", Faction.ERASERS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(PLAYER_2, "P2", Faction.ACTIVISTS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(PLAYER_3, "P3", Faction.REVISIONISTS, Instant.EPOCH, ConnectionStatus.CONNECTED));
        var config = new LobbyConfig("ABCD2345", 3, 5, Clock.systemUTC());
        return Lobby.reconstitute(LOBBY_ID, GAME_ID, PLAYER_1, players, LobbyStatus.STARTED, config);
    }
}
