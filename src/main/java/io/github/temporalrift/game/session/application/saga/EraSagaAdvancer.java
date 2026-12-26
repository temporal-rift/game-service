package io.github.temporalrift.game.session.application.saga;

import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.session.domain.ending.ObjectiveEndingPolicy;
import io.github.temporalrift.game.session.domain.event.EraEnded;
import io.github.temporalrift.game.session.domain.event.EraFailed;
import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.session.domain.event.GameEndedAbnormally;
import io.github.temporalrift.game.session.domain.event.ResolutionStarted;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameNotFoundException;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.session.domain.port.out.EraSagaRepository;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.session.domain.port.out.SessionEventPublisher;
import io.github.temporalrift.game.session.domain.saga.EraSagaState;
import io.github.temporalrift.game.session.domain.saga.EraSagaStatus;
import io.github.temporalrift.game.shared.application.SagaHandoffPublisher;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.ActionMode;

@Component
class EraSagaAdvancer {

    private static final int FINAL_ROUND = 3;
    private static final String RESOLUTION_FAILED_REASON = "resolution-failed";

    private final EraSagaRepository eraSagaRepository;
    private final GameRepository gameRepository;
    private final SessionEventPublisher eventPublisher;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final SagaHandoffPublisher sagaHandoffPublisher;
    private final AbandonmentEndingPublisher endingPublisher;
    private final PlayerAbandonmentProcessor abandonmentProcessor;
    private final ActionRoundRequests actionRoundRequests;
    private final Clock clock;

    EraSagaAdvancer(
            EraSagaRepository eraSagaRepository,
            GameRepository gameRepository,
            SessionEventPublisher eventPublisher,
            ApplicationEventPublisher applicationEventPublisher,
            AbandonmentEndingPublisher endingPublisher,
            PlayerAbandonmentProcessor abandonmentProcessor,
            ActionRoundRequests actionRoundRequests,
            Clock clock) {
        this.eraSagaRepository = eraSagaRepository;
        this.gameRepository = gameRepository;
        this.eventPublisher = eventPublisher;
        this.applicationEventPublisher = applicationEventPublisher;
        this.sagaHandoffPublisher = new SagaHandoffPublisher(applicationEventPublisher);
        this.endingPublisher = endingPublisher;
        this.abandonmentProcessor = abandonmentProcessor;
        this.actionRoundRequests = actionRoundRequests;
        this.clock = clock;
    }

    private static Optional<EraSagaStatus> findExpectedStatus(int roundNumber) {
        return switch (roundNumber) {
            case 1 -> Optional.of(EraSagaStatus.WAITING_ROUND_1);
            case 2 -> Optional.of(EraSagaStatus.WAITING_ROUND_2);
            case 3 -> Optional.of(EraSagaStatus.WAITING_ROUND_3);
            default -> Optional.empty();
        };
    }

    @Transactional(propagation = REQUIRES_NEW)
    void handleRoundSettled(RoundResolutionSettledApplicationEvent settled) {
        findExpectedStatus(settled.roundNumber())
                .ifPresent(expected -> eraSagaRepository
                        .findByGameIdWithLock(settled.gameId())
                        .filter(state -> state.status() == expected && state.eraNumber() == settled.eraNumber())
                        .filter(state -> gameRepository
                                .findById(state.gameId())
                                .filter(game -> game.actionMode() == ActionMode.TWO_SLOT)
                                .isPresent())
                        .ifPresent(state -> advanceRound(state, settled.roundNumber())));
    }

    @Transactional(propagation = REQUIRES_NEW)
    void handleResolutionFailed(UUID gameId, int eraNumber) {
        eraSagaRepository
                .findByGameIdWithLock(gameId)
                .filter(s -> s.status() == EraSagaStatus.WAITING_SCORES && s.eraNumber() == eraNumber)
                .ifPresent(state -> {
                    var game = gameRepository
                            .findByIdWithLock(gameId)
                            .orElseThrow(() -> new GameNotFoundException(gameId));
                    if (game.resolutionApplied(eraNumber)) {
                        return;
                    }
                    eraSagaRepository.save(state.withStatus(EraSagaStatus.FAILED));
                    publishEvent(gameId, new EraFailed(gameId, state.eraNumber(), RESOLUTION_FAILED_REASON));
                    if (game.status() == GameStatus.IN_PROGRESS) {
                        game.endAbnormally();
                        gameRepository.save(game);
                        var ended = new GameEndedAbnormally(gameId, GameEndedAbnormally.Reason.RESOLUTION_FAILED);
                        sagaHandoffPublisher.publish(eventPublisher::publish, envelope(gameId, ended));
                    }
                });
    }

    @Transactional(propagation = REQUIRES_NEW)
    void handleMarksBanked(ObjectiveMarksBanked banked) {
        var gameId = banked.gameId();
        eraSagaRepository
                .findByGameIdWithLock(gameId)
                .filter(state ->
                        state.status() == EraSagaStatus.WAITING_SCORES && state.eraNumber() == banked.eraNumber())
                .ifPresent(state -> {
                    var game = gameRepository
                            .findByIdWithLock(gameId)
                            .orElseThrow(() -> new GameNotFoundException(gameId));
                    if (game.objectiveMarkRules() == null
                            || !game.resolutionApplied(banked.eraNumber())
                            || game.status() != GameStatus.IN_PROGRESS) {
                        return;
                    }
                    var lobby = abandonmentProcessor.abandonDuePlayers(game);
                    var contenders = lobby.contenders();
                    if (contenders.isEmpty()) {
                        endWithoutPlayers(game, state);
                    } else if (contenders.size() == 1) {
                        endWithSurvivor(game, state, contenders.getFirst());
                    } else {
                        finishEra(game, state, banked, lobby);
                    }
                });
    }

    private void advanceRound(EraSagaState state, int roundNumber) {
        switch (roundNumber) {
            case FINAL_ROUND -> {
                eraSagaRepository.save(state.withStatus(EraSagaStatus.WAITING_SCORES));
                publishEvent(state.gameId(), new ResolutionStarted(state.gameId(), state.eraNumber()));
            }
            case 2 -> {
                var waiting = state.withStatus(EraSagaStatus.WAITING_BANDS);
                eraSagaRepository.save(waiting);
                openFinalRoundIfReady(waiting);
            }
            case 1 -> {
                eraSagaRepository.save(state.withStatus(EraSagaStatus.WAITING_ROUND_2));
                applicationEventPublisher.publishEvent(
                        actionRoundRequests.open(state.gameId(), state.eraNumber(), 2, state.playerIds()));
            }
            default -> throw new IllegalArgumentException("Invalid action round: " + roundNumber);
        }
    }

    @Transactional(propagation = REQUIRES_NEW)
    void handleBandsPublished(UUID gameId, int eraNumber) {
        eraSagaRepository
                .findByGameIdWithLock(gameId)
                .filter(state -> state.eraNumber() == eraNumber)
                .filter(state -> state.status() == EraSagaStatus.WAITING_ROUND_2
                        || state.status() == EraSagaStatus.WAITING_BANDS)
                .ifPresent(state -> {
                    var ready = state.markBandsPublished();
                    eraSagaRepository.save(ready);
                    openFinalRoundIfReady(ready);
                });
    }

    private void openFinalRoundIfReady(EraSagaState state) {
        if (state.status() != EraSagaStatus.WAITING_BANDS || !state.bandsPublished()) {
            return;
        }
        eraSagaRepository.save(state.withStatus(EraSagaStatus.WAITING_ROUND_3));
        applicationEventPublisher.publishEvent(
                actionRoundRequests.open(state.gameId(), state.eraNumber(), FINAL_ROUND, state.playerIds()));
    }

    private void endWithoutPlayers(Game game, EraSagaState state) {
        game.endAbnormally();
        gameRepository.save(game);
        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
        endingPublisher.publishAllPlayersAbandoned(game);
    }

    private void endWithSurvivor(Game game, EraSagaState state, LobbyPlayer winner) {
        game.end();
        gameRepository.save(game);
        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
        endingPublisher.publishLastPlayerStanding(game, winner);
    }

    private void finishEra(Game game, EraSagaState state, ObjectiveMarksBanked banked, Lobby lobby) {
        var gameId = game.id();
        game.endEra(game.objectiveMarkRules().maxEras());
        gameRepository.save(game);
        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));

        if (game.status() == GameStatus.ENDED_BY_STABILIZATION) {
            var stabilized = ObjectiveEndingPolicy.stabilize(banked, lobby);
            sagaHandoffPublisher.publish(eventPublisher::publish, envelope(gameId, stabilized));
        } else {
            var carryOverEvents = game.drainPendingCarryOverEvents();
            gameRepository.save(game);
            var nextEra = state.eraNumber() + 1;
            publishEvent(gameId, new EraEnded(gameId, state.eraNumber(), game.cascadedParadoxCounter(), nextEra));
            var eraStarted = new EraStarted(gameId, nextEra, carryOverEvents, state.playerIds());
            sagaHandoffPublisher.publish(eventPublisher::publish, envelope(gameId, eraStarted));
        }
    }

    private void publishEvent(UUID gameId, Object payload) {
        eventPublisher.publish(envelope(gameId, payload));
    }

    private <T> DomainEventEnvelope<T> envelope(UUID gameId, T payload) {
        return DomainEventEnvelope.create(
                gameId, Game.AGGREGATE_TYPE, gameId, DomainEventEnvelope.SCHEMA_VERSION_V1, payload, clock);
    }
}
