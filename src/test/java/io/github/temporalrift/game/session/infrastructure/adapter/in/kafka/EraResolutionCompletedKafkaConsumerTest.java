package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.AdjustedBandsPublishedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraTerminalResolution;
import io.github.temporalrift.game.session.application.saga.PlayerAbandonmentProcessor;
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
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CarryOverState;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;

@ExtendWith(MockitoExtension.class)
class EraResolutionCompletedKafkaConsumerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final UUID PLAYER_3 = UUID.randomUUID();
    static final int MAX_CASCADED = 3;

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @Mock
    ProcessedEventRepository processedEventRepository;

    @Mock
    EraSagaRepository eraSagaRepository;

    @Mock
    GameRepository gameRepository;

    @Mock
    PlayerAbandonmentProcessor abandonmentProcessor;

    @Mock
    SessionGameRulesPort gameRules;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    ObjectiveStateRepository states;

    EraResolutionCompletedKafkaConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new EraResolutionCompletedKafkaConsumer(
                processedEventRepository,
                eraSagaRepository,
                gameRepository,
                abandonmentProcessor,
                gameRules,
                states,
                new TimelineSessionWireMapperImpl(),
                JSON_MAPPER,
                applicationEventPublisher);
        lenient().when(abandonmentProcessor.abandonDuePlayers(any())).thenReturn(roster());
    }

    @Test
    void objectiveCollapsePreservesOnlyFirstCarryAndWaitsForBanking() {
        var game = new Game(GAME_ID, LOBBY_ID, List.of(), StandingsFormat.TOTAL, ActionMode.TWO_SLOT);
        game.startEra(0, 0);
        var seats = List.of(PLAYER_1, PLAYER_2, PLAYER_3);
        var saga = new EraSagaState(GAME_ID, 1, EraSagaStatus.WAITING_SCORES, seats);
        var draws = seats.stream()
                .map(id -> new ObjectiveState.Draw(id, UUID.randomUUID(), true, List.of()))
                .toList();
        var openings = seats.stream()
                .map(id -> new ObjectiveState.Opening(id, List.of()))
                .toList();
        givenClaimedBarrier();
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(saga));
        given(gameRules.maxCascadedParadoxes()).willReturn(MAX_CASCADED);
        given(states.findState(GAME_ID))
                .willReturn(Optional.of(new ObjectiveState(1, draws, openings, Map.of(), Set.of())));
        var payload = new EraResolutionCompletedPayload(
                GAME_ID,
                1,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(cascaded(PLAYER_1, 0), cascaded(PLAYER_2, 1), cascaded(PLAYER_3, 2)));
        consumer.handle(messageFor(payload));
        consumer.handle(messageFor(payload));
        assertThat(game.cascadedParadoxCounter()).isEqualTo(3);
        assertThat(game.status()).isEqualTo(GameStatus.IN_PROGRESS);
        assertThat(game.pendingCarryOverEvents())
                .containsExactly(new PendingCarryOverEvent(PLAYER_1, CarryOverState.CASCADED));
        then(applicationEventPublisher).should().publishEvent(new ObjectiveEraSettled(GAME_ID, 1, seats, Set.of()));
    }

    private Lobby roster() {
        var players = List.of(PLAYER_1, PLAYER_2, PLAYER_3).stream()
                .map(id -> new LobbyPlayer(id, "Player", Faction.PROPHETS, Instant.EPOCH, ConnectionStatus.CONNECTED))
                .toList();
        return Lobby.reconstitute(
                LOBBY_ID,
                GAME_ID,
                PLAYER_1,
                players,
                LobbyStatus.STARTED,
                new LobbyConfig("ABCD", 3, 5, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)));
    }

    @Test
    void staleClosureDoesNotApplyToANewerEra() {
        givenClaimedBarrier();
        var game = new Game(GAME_ID, LOBBY_ID, List.of(), StandingsFormat.TOTAL, ActionMode.TWO_SLOT);
        var saga = new EraSagaState(GAME_ID, 2, EraSagaStatus.WAITING_SCORES, List.of(PLAYER_1, PLAYER_2));
        given(gameRepository.findByIdWithLock(GAME_ID)).willReturn(Optional.of(game));
        given(eraSagaRepository.findByGameIdWithLock(GAME_ID)).willReturn(Optional.of(saga));
        consumer.handle(messageFor(resolution(1, stalled(UUID.randomUUID(), 0))));
        then(gameRepository).should(never()).save(any());
        then(applicationEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("duplicate barrier event is ignored without changing the cascade count")
    void handle_duplicateEventId_ignored() {
        var message = messageFor(resolution(1, cascaded(UUID.randomUUID(), 0)));
        given(processedEventRepository.tryMarkProcessed(eventIdOf(message), "session.era-resolution-completed"))
                .willReturn(false);

        consumer.handle(message);

        then(gameRepository).should(never()).findByIdWithLock(any());
    }

    @Test
    @DisplayName("unsupported barrier version is skipped before claiming the event")
    void handle_unsupportedVersion_skippedWithoutClaim() {
        consumer.handle(message("EraResolutionCompleted", 2, resolution(1, cascaded(UUID.randomUUID(), 0))));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(gameRepository).should(never()).findByIdWithLock(any());
    }

    @Test
    @DisplayName("barrier naming a different game than the header is discarded without mutating a game")
    void handle_mismatchedPayloadGameId_noGameMutation() {
        var otherGame = UUID.randomUUID();
        var resolution = new EraResolutionCompletedPayload(
                otherGame, 1, List.of(), List.of(), List.of(), List.of(), List.of(cascaded(UUID.randomUUID(), 0)));
        givenClaimedBarrier();

        consumer.handle(messageFor(resolution));

        then(gameRepository).should(never()).findByIdWithLock(any());
        then(gameRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("the retired namespaced event type is skipped before claiming the event")
    void handle_namespacedEventType_skippedWithoutClaim() {
        consumer.handle(message("timeline.EraResolutionCompleted", 1, resolution(1, cascaded(UUID.randomUUID(), 0))));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(gameRepository).should(never()).findByIdWithLock(any());
    }

    @Test
    @DisplayName("the renamed timeline band correction is skipped before claiming the event")
    void handle_adjustedBandsPublished_skippedWithoutClaim() {
        var body = JSON_MAPPER
                .writeValueAsString(new AdjustedBandsPublishedPayload(GAME_ID, 1, List.of()))
                .getBytes(StandardCharsets.UTF_8);
        var message = MessageBuilder.withPayload((Object) body)
                .setHeader("eventType", GeneratedChannelContract.ADJUSTED_BANDS_PUBLISHED_EVENT_TYPE)
                .setHeader("eventId", UUID.randomUUID().toString())
                .setHeader("aggregateId", GAME_ID.toString())
                .setHeader("aggregateType", "Game")
                .setHeader("gameId", GAME_ID.toString())
                .setHeader("occurredAt", Instant.now().toString())
                .setHeader("version", "1")
                .build();

        consumer.handle(message);

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(gameRepository).should(never()).findByIdWithLock(any());
    }

    private void givenClaimedBarrier() {
        given(processedEventRepository.tryMarkProcessed(any(), eq("session.era-resolution-completed")))
                .willReturn(true);
    }

    private static EraResolutionCompletedPayload resolution(
            int eraNumber, EraTerminalResolution... terminalResolutions) {
        return new EraResolutionCompletedPayload(
                GAME_ID, eraNumber, List.of(), List.of(), List.of(), List.of(), List.of(terminalResolutions));
    }

    private static EraTerminalResolution cascaded(UUID eventId, int revealIndex) {
        return new EraTerminalResolution(eventId, revealIndex, "CASCADED", null);
    }

    private static EraTerminalResolution stalled(UUID eventId, int revealIndex) {
        return new EraTerminalResolution(eventId, revealIndex, "STALLED", null);
    }

    private static UUID eventIdOf(Message<Object> message) {
        return UUID.fromString((String) message.getHeaders().get("eventId"));
    }

    private static Message<Object> messageFor(EraResolutionCompletedPayload resolution) {
        return message("EraResolutionCompleted", 1, resolution);
    }

    /** The published wire shape: envelope metadata in the headers, only the typed payload in the body. */
    private static Message<Object> message(String eventType, int version, EraResolutionCompletedPayload resolution) {
        var body = JSON_MAPPER.writeValueAsString(resolution).getBytes(StandardCharsets.UTF_8);
        return MessageBuilder.withPayload((Object) body)
                .setHeader("eventType", eventType)
                .setHeader("eventId", UUID.randomUUID().toString())
                .setHeader("aggregateId", GAME_ID.toString())
                .setHeader("aggregateType", "Game")
                .setHeader("gameId", GAME_ID.toString())
                .setHeader("occurredAt", Instant.now().toString())
                .setHeader("version", String.valueOf(version))
                .build();
    }
}
