package io.github.temporalrift.game.action.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanConflictException;
import io.github.temporalrift.game.action.domain.actionround.RoundStatus;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@PersistenceIntegrationTest
class SubmitRoundPlanConcurrencyIT {

    @Autowired
    ActionRoundRepository rounds;

    @Autowired
    PlayerStateRepository players;

    @Autowired
    TransactionTemplate transactions;

    @Autowired
    EntityManager entityManager;

    @Autowired
    GameEditionRepository editions;

    @Autowired
    ObjectiveStateRepository states;

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void acceptanceAndExpirySerializeOnTheSameRound(boolean acceptanceFirst) throws Exception {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var roundId = UUID.randomUUID();
        var deadline = Instant.parse("2099-01-01T00:01:00Z");
        var command = new RoundPlan(UUID.randomUUID(), playerId, null, null);
        var handler = new SubmitRoundPlanCommandHandler(
                rounds,
                players,
                mock(PlanCardValidator.class),
                mock(PlanSpecialReservation.class),
                mock(ActionEventPublisher.class),
                states,
                Clock.fixed(deadline.minusSeconds(1), ZoneOffset.UTC));
        transactions.executeWithoutResult(_ -> {
            editions.recordIfAbsent(gameId, ObjectiveMarkRules.FIVE_ERAS);
            var opening = new ObjectiveState.Opening(UUID.randomUUID(), List.of());
            states.saveState(gameId, new ObjectiveState(1, List.of(), List.of(opening), new HashMap<>(), Set.of()));
            rounds.save(new ActionRound(
                    roundId,
                    new ActionRoundConfig(gameId, 1, 1, 60, ActionMode.TWO_SLOT, deadline),
                    List.of(playerId)));
            players.save(new PlayerState(UUID.randomUUID(), gameId, playerId));
        });
        var firstHasLock = new CountDownLatch(1);
        var secondHasStarted = new CountDownLatch(1);
        var releaseFirst = new CountDownLatch(1);
        var firstPid = new AtomicInteger();
        var secondPid = new AtomicInteger();
        try (var executor = Executors.newFixedThreadPool(2)) {
            var accepted = executor.submit(() -> {
                try {
                    return transactions.execute(_ -> {
                        if (acceptanceFirst) {
                            firstPid.set(backendPid());
                        } else {
                            awaitLatch(firstHasLock);
                            secondPid.set(backendPid());
                            secondHasStarted.countDown();
                        }
                        var result = handler.handle(gameId, 1, 1, command);
                        if (acceptanceFirst) {
                            firstHasLock.countDown();
                            awaitLatch(releaseFirst);
                        }
                        return result;
                    });
                } catch (RoundPlanConflictException _) {
                    return null;
                }
            });
            var expiry = executor.submit(() -> transactions.executeWithoutResult(_ -> {
                if (acceptanceFirst) {
                    awaitLatch(firstHasLock);
                    secondPid.set(backendPid());
                    secondHasStarted.countDown();
                } else {
                    firstPid.set(backendPid());
                }
                var locked = rounds.findByGameIdAndEraNumberAndRoundNumberWithLock(gameId, 1, 1)
                        .orElseThrow();
                locked.close("TIMER_EXPIRED");
                rounds.save(locked);
                if (!acceptanceFirst) {
                    firstHasLock.countDown();
                    awaitLatch(releaseFirst);
                }
            }));
            try {
                awaitLatch(secondHasStarted);
                await().atMost(Duration.ofSeconds(5)).until(() -> isBlockedBy(secondPid.get(), firstPid.get()));
                assertThat(acceptanceFirst ? expiry.isDone() : accepted.isDone())
                        .isFalse();
            } finally {
                releaseFirst.countDown();
            }
            var receipt = accepted.get(15, TimeUnit.SECONDS);
            expiry.get(15, TimeUnit.SECONDS);
            assertThat(receipt).isEqualTo(acceptanceFirst ? command.planId() : null);
            transactions.executeWithoutResult(_ -> {
                var closed = rounds.findById(roundId).orElseThrow();
                assertThat(closed.status()).isEqualTo(RoundStatus.CLOSED);
                assertThat(closed.pendingPlayerIds()).isEmpty();
                if (acceptanceFirst) {
                    assertThat(closed.acceptedPlans()).containsExactly(command);
                    assertThat(handler.handle(gameId, 1, 1, command)).isEqualTo(command.planId());
                } else {
                    assertThat(closed.acceptedPlans()).isEmpty();
                }
            });
        } finally {
            transactions.executeWithoutResult(_ -> {
                entityManager
                        .createNativeQuery("delete from action_round where game_id = :game")
                        .setParameter("game", gameId)
                        .executeUpdate();
                entityManager
                        .createNativeQuery("delete from player_state where game_id = :game")
                        .setParameter("game", gameId)
                        .executeUpdate();
                entityManager
                        .createNativeQuery("delete from game_edition where game_id = :game")
                        .setParameter("game", gameId)
                        .executeUpdate();
            });
        }
    }

    private int backendPid() {
        return ((Number) entityManager
                        .createNativeQuery("select pg_backend_pid()")
                        .getSingleResult())
                .intValue();
    }

    private boolean isBlockedBy(int waitingPid, int blockingPid) {
        return Boolean.TRUE.equals(transactions.execute(_ -> entityManager
                .createNativeQuery("select :blocker = any(pg_blocking_pids(:waiter))")
                .setParameter("blocker", blockingPid)
                .setParameter("waiter", waitingPid)
                .getSingleResult()));
    }

    private static void awaitLatch(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Concurrent round operation did not start");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Concurrent round operation was interrupted", ex);
        }
    }
}
