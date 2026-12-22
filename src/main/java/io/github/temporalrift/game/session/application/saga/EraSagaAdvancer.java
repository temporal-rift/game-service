package io.github.temporalrift.game.session.application.saga;

import static org.springframework.transaction.annotation.Propagation.REQUIRES_NEW;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.session.domain.ending.NormalVictoryPolicy;
import io.github.temporalrift.game.session.domain.ending.ObjectiveEndingPolicy;
import io.github.temporalrift.game.session.domain.ending.SpecialEndingPolicy;
import io.github.temporalrift.game.session.domain.event.EraEnded;
import io.github.temporalrift.game.session.domain.event.EraFailed;
import io.github.temporalrift.game.session.domain.event.EraStarted;
import io.github.temporalrift.game.session.domain.event.GameEndedAbnormally;
import io.github.temporalrift.game.session.domain.event.ResolutionStarted;
import io.github.temporalrift.game.session.domain.event.TimelineStabilized;
import io.github.temporalrift.game.session.domain.event.WinConditionMet;
import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameNotFoundException;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyNotFoundException;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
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
import io.github.temporalrift.game.shared.application.SagaHandoffPublisher;
import io.github.temporalrift.game.shared.domain.event.ActionRoundClosed;
import io.github.temporalrift.game.shared.domain.event.EraPlaced;
import io.github.temporalrift.game.shared.domain.event.EraPlacementRequested;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

@Component
class EraSagaAdvancer {

    private static final int FINAL_ROUND = 3;
    private static final String RESOLUTION_FAILED_REASON = "resolution-failed";

    private final EraSagaRepository eraSagaRepository;
    private final EraSagaScoresUpdatedInboxRepository scoresUpdatedInbox;
    private final GameRepository gameRepository;
    private final LobbyRepository lobbyRepository;
    private final SessionEventPublisher eventPublisher;
    private final ApplicationEventPublisher applicationEventPublisher;
    private final SagaHandoffPublisher sagaHandoffPublisher;
    private final TimelineCollapsePublisher collapsePublisher;
    private final AbandonmentEndingPublisher endingPublisher;
    private final PlayerAbandonmentProcessor abandonmentProcessor;
    private final SessionGameRulesPort gameRules;
    private final SessionFactionObjectivePort factionObjectives;
    private final SessionVictoryRulesPort victoryRules;
    private final ActionRoundRequests actionRoundRequests;
    private final Clock clock;

    EraSagaAdvancer(
            EraSagaRepository eraSagaRepository,
            EraSagaScoresUpdatedInboxRepository scoresUpdatedInbox,
            GameRepository gameRepository,
            LobbyRepository lobbyRepository,
            SessionEventPublisher eventPublisher,
            ApplicationEventPublisher applicationEventPublisher,
            TimelineCollapsePublisher collapsePublisher,
            AbandonmentEndingPublisher endingPublisher,
            PlayerAbandonmentProcessor abandonmentProcessor,
            SessionGameRulesPort gameRules,
            SessionFactionObjectivePort factionObjectives,
            SessionVictoryRulesPort victoryRules,
            ActionRoundRequests actionRoundRequests,
            Clock clock) {
        this.eraSagaRepository = eraSagaRepository;
        this.scoresUpdatedInbox = scoresUpdatedInbox;
        this.gameRepository = gameRepository;
        this.lobbyRepository = lobbyRepository;
        this.eventPublisher = eventPublisher;
        this.applicationEventPublisher = applicationEventPublisher;
        this.sagaHandoffPublisher = new SagaHandoffPublisher(applicationEventPublisher);
        this.collapsePublisher = collapsePublisher;
        this.endingPublisher = endingPublisher;
        this.abandonmentProcessor = abandonmentProcessor;
        this.gameRules = gameRules;
        this.factionObjectives = factionObjectives;
        this.victoryRules = victoryRules;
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
    void handleRoundClosed(UUID gameId, ActionRoundClosed roundClosed) {
        findExpectedStatus(roundClosed.roundNumber())
                .ifPresent(expectedStatus -> eraSagaRepository
                        .findByGameIdWithLock(gameId)
                        .filter(s -> s.status() == expectedStatus && s.eraNumber() == roundClosed.eraNumber())
                        .ifPresent(state -> advanceRound(state, roundClosed.roundNumber())));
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

    // Returns whether this call actually advanced the saga, so EraSagaScoresUpdatedSweep can tell a
    // real recovery apart from a no-op caused by a concurrent sweep pass or listener redelivery
    // already having advanced (or claimed) this same era first.
    @Transactional(propagation = REQUIRES_NEW)
    boolean handleScoresUpdated(UUID gameId, ScoresUpdated scoresUpdated) {
        // Recorded durably before the status check below: ActionRoundClosed (round 3) sets
        // WAITING_SCORES and ScoresUpdated fires from an independent async chain (timeline-service
        // resolution -> scoring), so either can arrive first. If this one loses the race, the record
        // lets EraSagaScoresUpdatedSweep complete the transition later without a second delivery.
        // The era-end decision also waits for the era's timeline resolution to be recorded on the game: it carries the
        // events the next era inherits, and its consumer runs in an independent group that may be behind this one.
        // ResolutionAppliedApplicationEvent replays the recorded result once that consumer has caught up.
        scoresUpdatedInbox.save(scoresUpdated);
        return eraSagaRepository
                .findByGameIdWithLock(gameId)
                .filter(s -> s.status() == EraSagaStatus.WAITING_SCORES && s.eraNumber() == scoresUpdated.eraNumber())
                .map(state -> {
                    var game = gameRepository
                            .findByIdWithLock(gameId)
                            .orElseThrow(() -> new GameNotFoundException(gameId));
                    if (game.objectiveMarkRules() != null) {
                        return false;
                    }
                    if (game.status() == GameStatus.IN_PROGRESS && !game.resolutionApplied(scoresUpdated.eraNumber())) {
                        return false;
                    }
                    processScoresUpdated(game, state, scoresUpdated);
                    return true;
                })
                .orElse(false);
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
                    if (game.objectiveMarkRules() != null && game.resolutionApplied(eraNumber)) {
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
                        endWithSurvivor(game, state, contenders.getFirst(), 0);
                    } else {
                        finishEra(game, state, () -> ObjectiveEndingPolicy.stabilize(banked, lobby));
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

    private void processScoresUpdated(Game game, EraSagaState state, ScoresUpdated scoresUpdated) {
        var gameId = game.id();
        // A late collapse (a separate saga) or last player standing can end the game before this
        // era's scoring lands; both already published their ending.
        if (game.status() != GameStatus.IN_PROGRESS) {
            eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
            return;
        }
        var lobby = lobbyRepository
                .findByIdWithLock(game.lobbyId())
                .orElseThrow(() -> new LobbyNotFoundException(game.lobbyId()));
        abandonmentProcessor.abandonDuePlayers(gameId, lobby, clock.instant());
        // Under era placement the era is placed before any ending, the all-abandoned one included: scoring answers
        // with EraPlaced, and handleEraPlaced takes the decision. The seats abandoned by now are final for this era.
        if (game.standingsFormat() == StandingsFormat.ERA_PLACEMENT) {
            eraSagaRepository.save(state.withStatus(EraSagaStatus.WAITING_STANDINGS));
            applicationEventPublisher.publishEvent(
                    new EraPlacementRequested(gameId, scoresUpdated.eraNumber(), abandonedPlayerIds(lobby)));
            return;
        }
        decideEraEnd(game, lobby, state, scoresUpdated, Map.of());
    }

    /**
     * Takes the era-end decision once the era's standings arrive. Only a saga waiting for this era's standings acts,
     * so a repeated or stale {@link EraPlaced} does nothing.
     */
    @Transactional(propagation = REQUIRES_NEW)
    void handleEraPlaced(EraPlaced placed) {
        var gameId = placed.gameId();
        eraSagaRepository
                .findByGameIdWithLock(gameId)
                .filter(s -> s.status() == EraSagaStatus.WAITING_STANDINGS && s.eraNumber() == placed.eraNumber())
                .ifPresent(state -> {
                    var scoresUpdated = scoresUpdatedInbox
                            .find(gameId, placed.eraNumber())
                            .orElseThrow(() -> new IllegalStateException(
                                    "No recorded scores for game " + gameId + " era " + placed.eraNumber()));
                    var game = gameRepository
                            .findByIdWithLock(gameId)
                            .orElseThrow(() -> new GameNotFoundException(gameId));
                    if (game.status() != GameStatus.IN_PROGRESS) {
                        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
                        return;
                    }
                    var lobby = lobbyRepository
                            .findByIdWithLock(game.lobbyId())
                            .orElseThrow(() -> new LobbyNotFoundException(game.lobbyId()));
                    decideEraEnd(game, lobby, state, scoresUpdated, placed.matchPoints());
                });
    }

    /**
     * The single era-end decision. Under era placement {@code matchPoints} holds every seat's match points after this
     * era; it is empty when the game ranks by total score.
     */
    private void decideEraEnd(
            Game game,
            Lobby lobby,
            EraSagaState state,
            ScoresUpdated scoresUpdated,
            Map<UUID, MatchPoints> matchPoints) {
        var gameId = game.id();
        if (lobby.contenders().isEmpty()) {
            endWithoutPlayers(game, state);
            return;
        }
        var qualifiers = findQualifiers(gameId, scoresUpdated, lobby);
        if (!qualifiers.isEmpty()) {
            // Normal victory outranks a same-era collapse: the resolution consumer defers the
            // collapse decision while this saga awaits scoring, so reaching this branch with
            // qualifiers means victory wins regardless of which fact was processed first.
            game.end();
            gameRepository.save(game);
            eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
            // Shared victory: one fact per qualifier on the unchanged single-winner shape, so
            // the authoritative winner set is the set of WinConditionMet facts for this game.
            for (var qualifier : qualifiers) {
                var winConditionMet = new WinConditionMet(
                        gameId,
                        qualifier.playerId(),
                        qualifier.faction().name(),
                        qualifier.newTotal(),
                        qualifier.winType(),
                        qualifier.winConditions());
                sagaHandoffPublisher.publish(eventPublisher::publish, envelope(gameId, winConditionMet));
            }
            return;
        }
        // An abandonment during this era's scoring deferred the last-player-standing ending to this boundary,
        // so it is published with the committed totals.
        var contenders = lobby.contenders();
        if (contenders.size() == 1) {
            var winner = contenders.getFirst();
            endWithSurvivor(game, state, winner, newTotal(scoresUpdated, winner.playerId()));
            return;
        }
        if (game.collapsePending()) {
            game.endByCollapse();
            gameRepository.save(game);
            eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
            collapsePublisher.publishCollapse(game, scoresUpdated.eraNumber());
            return;
        }
        finishEra(game, state, () -> buildTimelineStabilized(game, scoresUpdated, lobby, matchPoints));
    }

    private void endWithoutPlayers(Game game, EraSagaState state) {
        game.endAbnormally();
        gameRepository.save(game);
        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
        endingPublisher.publishAllPlayersAbandoned(game);
    }

    private void endWithSurvivor(Game game, EraSagaState state, LobbyPlayer winner, int score) {
        game.end();
        gameRepository.save(game);
        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));
        endingPublisher.publishLastPlayerStanding(game, winner, score);
    }

    private void finishEra(Game game, EraSagaState state, Supplier<TimelineStabilized> result) {
        var gameId = game.id();
        game.endEra(game.maxEras(gameRules.maxEras()));
        gameRepository.save(game);
        eraSagaRepository.save(state.withStatus(EraSagaStatus.COMPLETED));

        if (game.status() == GameStatus.ENDED_BY_STABILIZATION) {
            var stabilized = result.get();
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

    /** One entry per player: an exclusive credit group adds zero-point entries for suppressed reasons. */
    private static List<ScoresUpdated.ScoreUpdate> credited(ScoresUpdated scoresUpdated) {
        return scoresUpdated.updates().stream()
                .filter(update -> !update.suppressed())
                .toList();
    }

    private static Set<UUID> abandonedPlayerIds(Lobby lobby) {
        return lobby.currentPlayers().stream()
                .filter(LobbyPlayer::abandoned)
                .map(LobbyPlayer::playerId)
                .collect(Collectors.toUnmodifiableSet());
    }

    private static int newTotal(ScoresUpdated scoresUpdated, UUID playerId) {
        return scoresUpdated.updates().stream()
                .filter(update -> update.playerId().equals(playerId))
                .mapToInt(ScoresUpdated.ScoreUpdate::newTotal)
                .findFirst()
                .orElse(0);
    }

    private record Qualifier(
            UUID playerId, Faction faction, int newTotal, String winType, List<String> winConditions) {}

    private List<Qualifier> findQualifiers(UUID gameId, ScoresUpdated scoresUpdated, Lobby lobby) {
        if (!victoryRules.normalVictory()) {
            return List.of();
        }
        var metByPlayer = new HashMap<UUID, Boolean>();
        for (var progress : factionObjectives.evaluate(gameId, scoresUpdated.eraNumber())) {
            metByPlayer.put(progress.playerId(), progress.objectiveMet());
        }
        var qualifiers = new ArrayList<Qualifier>();
        for (var update : credited(scoresUpdated)) {
            if (lobby.isAbandoned(update.playerId())) {
                continue;
            }
            boolean thresholdMet = update.newTotal() >= gameRules.winScoreThreshold();
            boolean objectiveMet = Boolean.TRUE.equals(metByPlayer.get(update.playerId()));
            if (thresholdMet || objectiveMet) {
                qualifiers.add(new Qualifier(
                        update.playerId(),
                        update.faction(),
                        update.newTotal(),
                        thresholdMet ? "SCORE_THRESHOLD" : "FACTION_OBJECTIVE",
                        winConditionsFor(thresholdMet, objectiveMet)));
            }
        }
        qualifiers.sort(Comparator.comparing(Qualifier::playerId));
        return NormalVictoryPolicy.winners(qualifiers, Qualifier::newTotal, victoryRules.scoreTiebreak());
    }

    private static List<String> winConditionsFor(boolean thresholdMet, boolean objectiveMet) {
        var winConditions = new ArrayList<String>();
        if (thresholdMet) {
            winConditions.add("SCORE_THRESHOLD");
        }
        if (objectiveMet) {
            winConditions.add("FACTION_OBJECTIVE");
        }
        return List.copyOf(winConditions);
    }

    private void publishEvent(UUID gameId, Object payload) {
        eventPublisher.publish(envelope(gameId, payload));
    }

    private <T> DomainEventEnvelope<T> envelope(UUID gameId, T payload) {
        return DomainEventEnvelope.create(
                gameId, Game.AGGREGATE_TYPE, gameId, DomainEventEnvelope.SCHEMA_VERSION_V1, payload, clock);
    }

    private TimelineStabilized buildTimelineStabilized(
            Game game, ScoresUpdated scoresUpdated, Lobby lobby, Map<UUID, MatchPoints> matchPoints) {
        var gameId = game.id();
        var progressByPlayer = new HashMap<UUID, SessionFactionObjectivePort.ObjectiveProgress>();
        for (var progress : factionObjectives.evaluate(gameId, scoresUpdated.eraNumber())) {
            progressByPlayer.put(progress.playerId(), progress);
        }
        var standings = credited(scoresUpdated).stream()
                .map(update -> {
                    var progress = progressByPlayer.get(update.playerId());
                    return new SpecialEndingPolicy.Standing(
                            update.playerId(),
                            update.faction(),
                            update.newTotal(),
                            progress == null ? 0 : progress.progressCount(),
                            progress == null ? 0 : progress.threshold(),
                            lobby.isAbandoned(update.playerId()));
                })
                .toList();
        var thresholds = gameRules.stabilizationThresholds();
        var winnerIds = game.standingsFormat() == StandingsFormat.ERA_PLACEMENT
                ? SpecialEndingPolicy.matchPointLeaders(standings, matchPoints)
                : SpecialEndingPolicy.stabilizationWinners(standings, thresholds, victoryRules.scoreTiebreak());
        var winners = new ArrayList<TimelineStabilized.PlayerFactionResult>();
        var losers = new ArrayList<TimelineStabilized.PlayerFactionResult>();
        for (var standing : standings) {
            boolean qualifyingWeaver = standing.faction() == Faction.WEAVERS
                    && SpecialEndingPolicy.qualifiesForStabilization(standing, thresholds);
            var result = new TimelineStabilized.PlayerFactionResult(
                    standing.playerId(),
                    standing.faction().name(),
                    qualifyingWeaver ? standing.objectiveProgress() : null);
            if (winnerIds.contains(standing.playerId())) {
                winners.add(result);
            } else {
                losers.add(result);
            }
        }
        return new TimelineStabilized(gameId, winners, losers);
    }
}
