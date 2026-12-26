package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.session.domain.game.DrawnFutureEvent;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.game.PendingCarryOverEvent;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.LobbyStatus;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.Faction;

@PersistenceIntegrationTest
class SessionPersistenceIT {

    static final int MAX_ERAS = 5;
    static final int MAX_CASCADED_PARADOXES = 3;
    static final int EVENTS_PER_ERA = 3;
    static final int EVENT_COUNT = 15;

    @Autowired
    LobbyRepository lobbyRepository;

    @Autowired
    GameRepository gameRepository;

    @Autowired
    Clock clock;

    @Test
    void lobby_save_and_findById_roundTripsAllFields() {
        var id = UUID.randomUUID();
        var gameId = UUID.randomUUID();
        var hostPlayerId = UUID.randomUUID();
        var player1 = new LobbyPlayer(
                hostPlayerId,
                "Alice",
                Faction.ERASERS,
                Instant.parse("2026-01-01T00:00:00Z"),
                ConnectionStatus.CONNECTED);
        var player2 = new LobbyPlayer(
                UUID.randomUUID(),
                "Bob",
                Faction.PROPHETS,
                Instant.parse("2026-01-01T00:00:00Z"),
                ConnectionStatus.CONNECTED);
        var players = new ArrayList<LobbyPlayer>();
        players.add(player1);
        players.add(player2);

        var lobby = new Lobby(id, gameId, hostPlayerId, players, new LobbyConfig("SAVE01", 2, 5, clock));
        lobbyRepository.save(lobby);

        var loaded = lobbyRepository.findById(id);

        assertThat(loaded).isPresent();
        var result = loaded.get();
        assertThat(result.id()).isEqualTo(id);
        assertThat(result.gameId()).isEqualTo(gameId);
        assertThat(result.hostPlayerId()).isEqualTo(hostPlayerId);
        assertThat(result.joinCode()).isEqualTo("SAVE01");
        assertThat(result.status()).isEqualTo(LobbyStatus.WAITING);
        assertThat(result.currentPlayers()).hasSize(2);

        var loadedPlayer = result.currentPlayers().stream()
                .filter(p -> p.playerId().equals(hostPlayerId))
                .findFirst();
        assertThat(loadedPlayer).isPresent();
        assertThat(loadedPlayer.get().playerName()).isEqualTo("Alice");
        assertThat(result.hostPlayerId()).isEqualTo(hostPlayerId);
        assertThat(loadedPlayer.get().faction()).isEqualTo(Faction.ERASERS);
    }

    @Test
    void lobby_findByJoinCode_returnsCorrectLobby() {
        var id = UUID.randomUUID();
        var hostPlayerId = UUID.randomUUID();
        var lobby = new Lobby(
                id, UUID.randomUUID(), hostPlayerId, new ArrayList<>(), new LobbyConfig("FIND01", 2, 5, clock));
        lobbyRepository.save(lobby);

        var found = lobbyRepository.findByJoinCode("FIND01");

        assertThat(found).isPresent();
        assertThat(found.get().id()).isEqualTo(id);
        assertThat(found.get().joinCode()).isEqualTo("FIND01");
    }

    @Test
    void lobby_findByJoinCode_unknownCode_returnsEmpty() {
        assertThat(lobbyRepository.findByJoinCode("XXXXX")).isEmpty();
    }

    @Test
    void lobby_save_withBoundaryLengthPlayerName_persistsItUnchanged() {
        var id = UUID.randomUUID();
        var gameId = UUID.randomUUID();
        var hostPlayerId = UUID.randomUUID();
        var boundaryName = "A".repeat(LobbyPlayer.MAX_PLAYER_NAME_LENGTH);
        var player = new LobbyPlayer(
                hostPlayerId, boundaryName, null, Instant.parse("2026-01-01T00:00:00Z"), ConnectionStatus.CONNECTED);

        var lobby = new Lobby(
                id, gameId, hostPlayerId, new ArrayList<>(List.of(player)), new LobbyConfig("BOUND1", 2, 5, clock));
        lobbyRepository.save(lobby);

        var loaded = lobbyRepository.findById(id).orElseThrow();
        assertThat(loaded.currentPlayers())
                .singleElement()
                .satisfies(loadedPlayer -> assertThat(loadedPlayer.playerName()).isEqualTo(boundaryName));
    }

    @Test
    void reloadPreservesTheRuleEditionAndTheOrderedDrawMapping() {
        var cardId = UUID.randomUUID();
        var game = new Game(UUID.randomUUID(), UUID.randomUUID(), List.of(cardId));
        var eventId = UUID.randomUUID();
        var drawn = new DrawnFutureEvent(cardId, List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()));
        game.startEra(0, 1);
        game.recordDrawnEvents(Map.of(eventId, drawn));
        gameRepository.save(game);
        var recovered = gameRepository.findById(game.id()).orElseThrow();
        assertThat(recovered.objectiveMarkRules().maxEras()).isEqualTo(5);
        assertThat(recovered.objectiveMarkRules().maxMarksPerEra()).isOne();
        assertThat(recovered.drawnEvent(eventId)).isEqualTo(drawn);
    }

    @Test
    void activeGameWithoutAnEditionCannotResume(@Autowired GameJpaRepository games) {
        var row = new GameJpaEntity();
        row.setId(UUID.randomUUID());
        row.setLobbyId(UUID.randomUUID());
        row.setStatus(GameStatus.IN_PROGRESS.name());
        games.saveAndFlush(row);

        assertThat(gameRepository.hasIncompatibleActiveGame()).isTrue();
    }

    @Test
    void game_save_and_findById_roundTripsAllFields() {
        var id = UUID.randomUUID();
        var lobbyId = UUID.randomUUID();
        var eventIds = IntStream.range(0, EVENT_COUNT)
                .mapToObj(ignored -> UUID.randomUUID())
                .collect(Collectors.toCollection(ArrayList::new));

        var game = new Game(id, lobbyId, eventIds);
        gameRepository.save(game);
        assertThat(gameRepository.hasIncompatibleActiveGame()).isFalse();
        var loaded = gameRepository.findById(id);

        assertThat(loaded).isPresent();
        var result = loaded.get();
        assertThat(result.id()).isEqualTo(id);
        assertThat(result.lobbyId()).isEqualTo(lobbyId);
        assertThat(result.status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(result.eraCounter()).isZero();
        assertThat(result.cascadedParadoxCounter()).isZero();
        assertThat(result.eventDeck()).containsExactlyElementsOf(eventIds);
    }

    @Test
    void game_save_and_findById_roundTripsDistinctCascadedEventIdsAndCollapsePending() {
        var id = UUID.randomUUID();
        var lobbyId = UUID.randomUUID();
        var eventIds = IntStream.range(0, EVENT_COUNT)
                .mapToObj(ignored -> UUID.randomUUID())
                .collect(Collectors.toCollection(ArrayList::new));

        var game = new Game(id, lobbyId, eventIds);
        var reCascadingEvent = UUID.randomUUID();
        var thirdCascadedEvent = UUID.randomUUID();
        game.recordCascadedParadoxesInRevealOrder(List.of(reCascadingEvent), MAX_CASCADED_PARADOXES);
        gameRepository.save(game);
        // Re-cascading the same event in a later era must not count it again.
        game.recordCascadedParadoxesInRevealOrder(
                List.of(reCascadingEvent, UUID.randomUUID(), thirdCascadedEvent), MAX_CASCADED_PARADOXES);
        gameRepository.save(game);

        var result = gameRepository.findById(id).orElseThrow();

        assertThat(result.cascadedParadoxCounter()).isEqualTo(MAX_CASCADED_PARADOXES);
        assertThat(result.cascadedEventIds())
                .hasSize(MAX_CASCADED_PARADOXES)
                .contains(reCascadingEvent, thirdCascadedEvent);
        assertThat(result.collapsePending()).isTrue();
    }

    @Test
    void game_save_afterEraStarted_persistsUpdatedState() {
        var id = UUID.randomUUID();
        var eventIds = IntStream.range(0, EVENT_COUNT)
                .mapToObj(ignored -> UUID.randomUUID())
                .collect(Collectors.toCollection(ArrayList::new));

        var game = new Game(id, UUID.randomUUID(), eventIds);
        game.startEra(0, EVENTS_PER_ERA);
        gameRepository.save(game);

        var loaded = gameRepository.findById(id).orElseThrow();

        assertThat(loaded.eraCounter()).isEqualTo(1);
        assertThat(loaded.eventDeck()).hasSize(EVENT_COUNT - EVENTS_PER_ERA);
        assertThat(loaded.eventDeck()).containsExactlyElementsOf(game.eventDeck());
    }

    @Test
    void game_save_and_findById_preservesPendingCascadesInOrder() {
        var id = UUID.randomUUID();
        var firstCarryOverEvent = UUID.randomUUID();
        var secondCarryOverEvent = UUID.randomUUID();
        var game = new Game(id, UUID.randomUUID(), new ArrayList<>());
        game.recordPendingCarryOverEvents(List.of(
                new PendingCarryOverEvent(firstCarryOverEvent, CarryOverState.STALLED),
                new PendingCarryOverEvent(secondCarryOverEvent, CarryOverState.CASCADED)));
        gameRepository.save(game);

        var loaded = gameRepository.findById(id).orElseThrow();

        assertThat(loaded.pendingCarryOverEvents())
                .containsExactly(
                        new PendingCarryOverEvent(firstCarryOverEvent, CarryOverState.STALLED),
                        new PendingCarryOverEvent(secondCarryOverEvent, CarryOverState.CASCADED));
    }
}
