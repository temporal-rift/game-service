package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraTerminalResolution;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ObjectiveEvaluation;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.Reason;
import io.github.temporalrift.game.GameServiceIntegrationTest;
import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.session.domain.event.TimelineStabilized;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.lobby.LobbyStatus;
import io.github.temporalrift.game.session.domain.port.out.EraSagaRepository;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.kafka.OutboundIntegrationEvent;

@GameServiceIntegrationTest
class ObjectiveSettlementIT {
    @Autowired
    EraResolutionCompletedKafkaConsumer consumer;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    GameRepository games;

    @Autowired
    LobbyRepository lobbies;

    @Autowired
    EraSagaRepository sagas;

    @Autowired
    GameEditionRepository editions;

    @Autowired
    ObjectiveStateRepository states;

    @Autowired
    ObjectiveLedgerRepository ledgers;

    @Autowired
    ScoringPlayerRepository players;

    @Autowired
    GetScoresUseCase scores;

    @Autowired
    GetScoringHistoryUseCase history;

    @Autowired
    ApplicationEventPublisher publisher;

    @Autowired
    ApplicationEventMulticaster multicaster;

    @Autowired
    ObjectMapper json;

    private final UUID gameId = UUID.randomUUID();
    private final UUID a = UUID.randomUUID();
    private final UUID b = UUID.randomUUID();
    private final UUID c = UUID.randomUUID();
    private final List<UUID> seats = List.of(a, b, c);
    private final UUID event = UUID.randomUUID();
    private final UUID winner = UUID.randomUUID();
    private final UUID stalled = UUID.randomUUID();
    private final UUID cascade = UUID.randomUUID();

    @Test
    void retriesCannotRebankOrAdvanceBeforeValidEvidence() {
        transactions.executeWithoutResult(_ -> seedFinalEra());
        var invalid = message(null);
        assertThatThrownBy(() -> consumer.handle(invalid))
                .isInstanceOf(tools.jackson.core.JacksonException.class)
                .hasMessageContaining("objectiveEvaluations");
        assertThat(games.findById(gameId).orElseThrow().resolutionApplied(5)).isFalse();

        var facts = new CopyOnWriteArrayList<Object>();
        var outbound = new CopyOnWriteArrayList<OutboundIntegrationEvent>();
        ApplicationListener<PayloadApplicationEvent<?>> listener = e -> {
            var payload = e.getPayload();
            if (payload instanceof OutboundIntegrationEvent wire
                    && gameId.toString().equals(wire.key())) {
                outbound.add(wire);
            }
            if ((payload instanceof EraScored scored
                            && gameId.equals(scored.snapshot().gameId()))
                    || (payload instanceof TimelineStabilized result && gameId.equals(result.gameId()))) {
                facts.add(payload);
            }
        };
        multicaster.addApplicationListener(listener);
        try {
            var evidence = List.of(
                    new ObjectiveEvaluation(a, stalled, null, true, Reason.QUALIFIED),
                    new ObjectiveEvaluation(b, event, winner, true, Reason.QUALIFIED),
                    new ObjectiveEvaluation(c, event, winner, true, Reason.QUALIFIED));
            var valid = message(evidence);
            consumer.handle(valid);
            consumer.handle(valid);
            consumer.handle(message(evidence));
            await().atMost(Duration.ofSeconds(20))
                    .untilAsserted(() -> assertThat(
                                    games.findById(gameId).orElseThrow().status())
                            .isEqualTo(GameStatus.ENDED_BY_STABILIZATION));
            assertThat(facts).hasSize(2);
            var scored = (EraScored) facts.getFirst();
            assertThat(scored.cascadeCount()).isOne();
            var snapshot = scored.snapshot();
            assertThat(snapshot.marks()).containsExactly(new Mark(a, 0, 3), new Mark(b, 1, 3), new Mark(c, 0, 4));
            transactions.executeWithoutResult(_ -> {
                var state = states.lockState(gameId).orElseThrow();
                assertThat(state.actor(b).marks()).containsExactly(5);
                assertThat(state.actor(a).marks()).isEmpty();
                assertThat(state.actor(c).marks()).isEmpty();
            });
            var result = (TimelineStabilized) facts.getLast();
            assertThat(result.winners())
                    .extracting(TimelineStabilized.PlayerFactionResult::playerId)
                    .containsExactly(a, b);
            assertThat(games.findById(gameId).orElseThrow().pendingCarryOverEvents())
                    .isEmpty();
            await().atMost(Duration.ofSeconds(20))
                    .untilAsserted(() -> assertThat(outbound)
                            .extracting(OutboundIntegrationEvent::eventType)
                            .containsSubsequence("ObjectiveMarksBanked", "TimelineStabilized", "GameEnded")
                            .doesNotContain("ScoresUpdated", "EraStandingsUpdated"));
            var publicMarks = outbound.stream()
                    .filter(wire -> wire.eventType().equals("ObjectiveMarksBanked"))
                    .toList();
            assertThat(publicMarks).hasSize(1);
            assertThat(publicMarks.getFirst().payload()).isEqualTo(json.valueToTree(snapshot));
            var finalScores = outbound.stream()
                    .filter(wire -> wire.eventType().equals("GameEnded"))
                    .findFirst()
                    .orElseThrow()
                    .payload()
                    .path("finalScores");
            assertThat(finalScores.size()).isEqualTo(3);
            assertThat(finalScores.get(0).path("objectiveMarks").asInt()).isEqualTo(3);
            assertThat(finalScores.get(2).path("objectiveMarks").asInt()).isEqualTo(4);
            transactions.executeWithoutResult(_ -> {
                var retry = new ObjectiveEraSettled(gameId, 5, 1, seats, Set.of(a));
                assertThat(ledgers.append(retry)).isEmpty();
                publisher.publishEvent(scored);
            });
            var current = scores.handle(new GetScoresUseCase.Query(gameId, a));
            assertThat(current.scores())
                    .extracting(GetScoresUseCase.PlayerScoreRow::objectiveMarks)
                    .containsExactly(3, 3, 4);
            var response = history.handle(new GetScoringHistoryUseCase.Query(gameId, b));
            assertThat(current.eraNumber())
                    .isEqualTo(response.objectiveMarkHistory().size());
            assertThat(response.objectiveMarkHistory()).hasSize(5).last().isEqualTo(snapshot);
        } finally {
            multicaster.removeApplicationListener(listener);
        }
    }

    private void seedFinalEra() {
        var lobbyId = UUID.randomUUID();
        var roster = List.of(
                new LobbyPlayer(a, "Alpha", Faction.ERASERS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(b, "Beta", Faction.ACTIVISTS, Instant.EPOCH.plusSeconds(1), ConnectionStatus.CONNECTED),
                new LobbyPlayer(
                        c, "Gamma", Faction.PROPHETS, Instant.EPOCH.plusSeconds(2), ConnectionStatus.ABANDONED));
        lobbies.save(Lobby.reconstitute(
                lobbyId,
                gameId,
                a,
                roster,
                LobbyStatus.STARTED,
                new LobbyConfig(
                        gameId.toString().substring(0, 8).toUpperCase(),
                        3,
                        5,
                        Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))));
        var game = new Game(gameId, lobbyId, List.of());
        for (int i = 1; i <= 5; i++) {
            game.startEra(0, 0);
        }
        games.save(game);
        sagas.save(new EraSagaState(gameId, 5, EraSagaStatus.WAITING_SCORES, seats));
        for (int i = 0; i < roster.size(); i++) {
            players.upsertPlayer(gameId, seats.get(i), roster.get(i).playerName(), i + 1);
        }
        editions.recordIfAbsent(gameId, ObjectiveMarkRules.FIVE_ERAS);
        var draws = List.of(event, stalled, cascade).stream()
                .map(id -> new ObjectiveState.Draw(id, UUID.randomUUID(), true, List.of(winner)))
                .toList();
        var opening = draws.stream()
                .map(draw -> new ObjectiveState.Opening(draw.eventId(), List.of()))
                .toList();
        states.saveState(gameId, new ObjectiveState(5, draws, opening, Map.of(), Set.of()));
        for (int i = 1; i <= 4; i++) {
            var recipients = switch (i) {
                case 4 -> Set.of(c);
                case 3 -> Set.of(a, c);
                default -> Set.copyOf(seats);
            };
            ledgers.append(new ObjectiveEraSettled(gameId, i, 0, seats, recipients));
        }
    }

    private Message<Object> message(List<ObjectiveEvaluation> evaluations) {
        var body = new EraResolutionCompletedPayload(
                gameId,
                5,
                List.of(),
                List.of(),
                List.of(),
                evaluations,
                List.of(
                        new EraTerminalResolution(event, 0, "OUTCOME_APPLIED", winner),
                        new EraTerminalResolution(stalled, 1, "STALLED", null),
                        new EraTerminalResolution(cascade, 2, "CASCADED", null)));
        return MessageBuilder.withPayload((Object) json.writeValueAsBytes(body))
                .setHeader("eventType", "EraResolutionCompleted")
                .setHeader("eventId", UUID.randomUUID().toString())
                .setHeader("gameId", gameId.toString())
                .setHeader("version", "1")
                .build();
    }
}
