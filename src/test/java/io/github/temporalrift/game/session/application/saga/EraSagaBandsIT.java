package io.github.temporalrift.game.session.application.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ApplicationListener;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.context.event.ApplicationEventMulticaster;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.temporalrift.game.GameServiceIntegrationTest;
import io.github.temporalrift.game.action.application.ActionRoundEventPublication;
import io.github.temporalrift.game.action.domain.actionround.RoundPlans;
import io.github.temporalrift.game.action.domain.actionround.RoundStatus;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.port.out.EraSagaRepository;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.LobbyRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.domain.event.StartActionRoundRequested;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;

@GameServiceIntegrationTest
class EraSagaBandsIT {

    @Autowired
    EraSagaRepository repository;

    @Autowired
    GameRepository games;

    @Autowired
    GameEditionRepository editions;

    @Autowired
    LobbyRepository lobbies;

    @Autowired
    EraSagaAdvancer advancer;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ApplicationEventMulticaster multicaster;

    @Autowired
    SessionGameRulesPort rules;

    @Autowired
    ActionRoundRepository rounds;

    @Autowired
    ActionEventPublisher actionEvents;

    @Autowired
    ApplicationEventPublisher events;

    @Autowired
    ActionRoundRequests requests;

    @Autowired
    Clock clock;

    @Test
    void defaultGameAdvancesExactlyOnceOnSettlementAfterRoundOneCloses() {
        var gameId = createSaga(EraSagaStatus.WAITING_ROUND_1);
        var players = repository.findByGameId(gameId).orElseThrow().playerIds();
        transactions.executeWithoutResult(_ -> events.publishEvent(requests.open(gameId, 2, 1, players)));
        await().atMost(Duration.ofSeconds(15))
                .until(() -> rounds.findByGameIdAndEraNumberAndRoundNumber(gameId, 2, 1)
                        .isPresent());
        transactions.executeWithoutResult(_ -> {
            var round = rounds.findByGameIdAndEraNumberAndRoundNumberWithLock(gameId, 2, 1)
                    .orElseThrow();
            RoundPlans.pass(round, players.getFirst());
            rounds.save(round);
            ActionRoundEventPublication.publish(round, actionEvents, clock);
        });
        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(rounds.findByGameIdAndEraNumberAndRoundNumber(gameId, 2, 1)
                                .orElseThrow()
                                .status())
                        .isEqualTo(RoundStatus.CLOSED));
        assertThat(repository.findByGameId(gameId).orElseThrow().status()).isEqualTo(EraSagaStatus.WAITING_ROUND_1);
        assertThat(rounds.findByGameIdAndEraNumberAndRoundNumber(gameId, 2, 2)).isEmpty();

        var settlement = new RoundResolutionSettledApplicationEvent(gameId, 2, 1);
        advancer.handleRoundSettled(settlement);
        advancer.handleRoundSettled(settlement);

        await().atMost(Duration.ofSeconds(15))
                .untilAsserted(() -> assertThat(roundCount(gameId, 2)).isOne());
        assertThat(repository.findByGameId(gameId).orElseThrow().status()).isEqualTo(EraSagaStatus.WAITING_ROUND_2);
    }

    @Test
    void earlyReadiness_survivesReloadAndOpensRoundThreeAfterSettlement() {
        var gameId = createSaga();
        advancer.handleBandsPublished(gameId, 2);

        var reloaded = repository.findByGameId(gameId).orElseThrow();
        assertThat(reloaded.bandsPublished()).isTrue();
        assertThat(reloaded.status()).isEqualTo(EraSagaStatus.WAITING_ROUND_2);
        assertThat(roundCount(gameId)).isZero();
        assertThat(timerCount(gameId)).isZero();

        advancer.handleRoundSettled(settlement(gameId));
        awaitRound(gameId);
    }

    @Test
    void lateReadiness_keepsRoundAndTimerClosedUntilPublished() {
        var gameId = createSaga();
        advancer.handleRoundSettled(settlement(gameId));

        assertThat(repository.findByGameId(gameId).orElseThrow().status()).isEqualTo(EraSagaStatus.WAITING_BANDS);
        assertThat(roundCount(gameId)).isZero();
        assertThat(timerCount(gameId)).isZero();

        advancer.handleBandsPublished(gameId, 1);
        assertThat(roundCount(gameId)).isZero();
        advancer.handleBandsPublished(gameId, 2);
        awaitRound(gameId);
    }

    @Test
    void concurrentAndRepeatedFacts_requestRoundThreeExactlyOnce() throws Exception {
        var gameId = createSaga();
        var requestCount = new AtomicInteger();
        ApplicationListener<PayloadApplicationEvent<?>> observer = event -> {
            if (event.getPayload() instanceof StartActionRoundRequested request
                    && request.gameId().equals(gameId)) {
                requestCount.incrementAndGet();
            }
        };
        multicaster.addApplicationListener(observer);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var settled = executor.submit(() -> advancer.handleRoundSettled(settlement(gameId)));
            var bands = executor.submit(() -> advancer.handleBandsPublished(gameId, 2));
            settled.get(10, TimeUnit.SECONDS);
            bands.get(10, TimeUnit.SECONDS);
            advancer.handleRoundSettled(settlement(gameId));
            advancer.handleBandsPublished(gameId, 2);

            assertThat(requestCount).hasValue(1);
            awaitRound(gameId);
        } finally {
            multicaster.removeApplicationListener(observer);
        }
    }

    private UUID createSaga() {
        return createSaga(EraSagaStatus.WAITING_ROUND_2);
    }

    private UUID createSaga(EraSagaStatus status) {
        var gameId = UUID.randomUUID();
        var lobbyId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var joinedAt = Instant.parse("2026-01-01T00:00:00Z");
        transactions.executeWithoutResult(_ -> {
            // Opening a round resolves the participants who have not abandoned from the game's lobby.
            editions.recordIfAbsent(gameId, ObjectiveMarkRules.FIVE_ERAS);
            games.save(new Game(gameId, lobbyId, List.of(UUID.randomUUID())));
            lobbies.save(new Lobby(
                    lobbyId,
                    gameId,
                    playerId,
                    List.of(new LobbyPlayer(playerId, "Player", null, joinedAt, ConnectionStatus.CONNECTED)),
                    new LobbyConfig(
                            UUID.randomUUID().toString().substring(0, 8).toUpperCase(),
                            1,
                            5,
                            Clock.fixed(joinedAt, ZoneOffset.UTC))));
            repository.save(new EraSagaState(gameId, 2, status, List.of(playerId)));
        });
        return gameId;
    }

    private RoundResolutionSettledApplicationEvent settlement(UUID gameId) {
        return new RoundResolutionSettledApplicationEvent(gameId, 2, 2);
    }

    private void awaitRound(UUID gameId) {
        await().atMost(Duration.ofSeconds(15)).untilAsserted(() -> {
            assertThat(roundCount(gameId)).isEqualTo(1);
            assertThat(timerCount(gameId)).isEqualTo(1);
        });
    }

    private int roundCount(UUID gameId) {
        return roundCount(gameId, 3);
    }

    private int roundCount(UUID gameId, int round) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM action_round WHERE game_id = ? AND era_number = 2 AND round_number = ?",
                Integer.class,
                gameId,
                round);
    }

    private int timerCount(UUID gameId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM action_round_saga_state "
                        + "WHERE game_id = ? AND era_number = 2 AND round_number = 3",
                Integer.class,
                gameId);
    }
}
