package io.github.temporalrift.game.scoring.application.command;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.context.PlayerFaction;
import io.github.temporalrift.game.scoring.domain.playerscore.ExclusiveCredit;
import io.github.temporalrift.game.scoring.domain.playerscore.PlayerScore;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.PlayerScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.RevisionistExposureRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoreRulesPort;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.application.SagaHandoffPublisher;
import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.Faction;

@Component
public class UpdateScoresCommandHandler {

    private final PlayerScoreRepository playerScoreRepository;
    private final EraScoringContextRepository contextRepository;
    private final EraScoreEvaluator eraScoreEvaluator;
    private final RevisionistExposureRepository revisionistExposureRepository;
    private final GameEraLimits eraLimits;
    private final ScoreRulesPort scoreRulesPort;
    private final ScoringEventPublisher scoringEventPublisher;
    private final EraScoreRepository eraScoreRepository;
    private final SagaHandoffPublisher sagaHandoffPublisher;
    private final Clock clock;

    public UpdateScoresCommandHandler(
            PlayerScoreRepository playerScoreRepository,
            EraScoringContextRepository contextRepository,
            EraScoreEvaluator eraScoreEvaluator,
            RevisionistExposureRepository revisionistExposureRepository,
            GameEraLimits eraLimits,
            ScoreRulesPort scoreRulesPort,
            ScoringEventPublisher scoringEventPublisher,
            EraScoreRepository eraScoreRepository,
            ApplicationEventPublisher applicationEventPublisher,
            Clock clock) {
        this.eraScoreRepository = Objects.requireNonNull(eraScoreRepository);
        this.playerScoreRepository = Objects.requireNonNull(playerScoreRepository);
        this.contextRepository = Objects.requireNonNull(contextRepository);
        this.eraScoreEvaluator = Objects.requireNonNull(eraScoreEvaluator);
        this.revisionistExposureRepository = Objects.requireNonNull(revisionistExposureRepository);
        this.eraLimits = Objects.requireNonNull(eraLimits);
        this.scoreRulesPort = Objects.requireNonNull(scoreRulesPort);
        this.scoringEventPublisher = Objects.requireNonNull(scoringEventPublisher);
        this.sagaHandoffPublisher = new SagaHandoffPublisher(Objects.requireNonNull(applicationEventPublisher));
        this.clock = Objects.requireNonNull(clock);
    }

    public void handle(UpdateEraScoresCommand command) {
        var context = contextRepository.getRequired(command.gameId(), command.eraNumber());

        Map<UUID, PlayerScore> scoresByPlayer = new HashMap<>();
        for (var existing : playerScoreRepository.findAllByGameIdWithLock(command.gameId())) {
            scoresByPlayer.put(existing.playerId(), existing);
        }
        for (var player : context.players()) {
            scoresByPlayer.computeIfAbsent(
                    player.playerId(),
                    id -> new PlayerScore(UUID.randomUUID(), command.gameId(), id, player.faction()));
        }

        Map<UUID, Integer> initialTotals = scoresByPlayer.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().totalScore()));

        var decisions = new ArrayList<>(eraScoreEvaluator.evaluate(context, command.outcomes()));
        // Scored with the final era, not at game end, so the bonus can still decide the era-end victory check.
        if (command.eraNumber() == eraLimits.maxEras(command.gameId())) {
            decisions.addAll(eraScoreEvaluator.untracedRevisionistDecisions(
                    context, revisionistExposureRepository.exposedPlayerIds(command.gameId())));
        }

        Map<UUID, List<PlayerScoreDecision>> decisionsByPlayer = decisions.stream()
                .collect(Collectors.groupingBy(PlayerScoreDecision::playerId, LinkedHashMap::new, Collectors.toList()));

        Map<UUID, List<PlayerScoreDecision>> creditedByPlayer = new HashMap<>();
        Map<UUID, List<SuppressedDecision>> suppressedByPlayer = new HashMap<>();
        for (var entry : decisionsByPlayer.entrySet()) {
            var score = scoresByPlayer.get(entry.getKey());
            if (score == null) {
                continue;
            }
            var playerDecisions = entry.getValue();
            var suppressions = ExclusiveCredit.suppressions(
                    playerDecisions.stream().map(PlayerScoreDecision::reason).toList(), scoreRulesPort.creditGroups());
            for (int index = 0; index < playerDecisions.size(); index++) {
                var decision = playerDecisions.get(index);
                var suppressedBy = suppressions.get(index);
                if (suppressedBy == null) {
                    score.apply(
                            decision.eraNumber(),
                            decision.reason(),
                            scoreRulesPort.pointsDelta(decision.reason()) * decision.multiplier());
                    creditedByPlayer
                            .computeIfAbsent(entry.getKey(), id -> new ArrayList<>())
                            .add(decision);
                } else {
                    score.suppress(decision.eraNumber(), decision.reason(), suppressedBy);
                    suppressedByPlayer
                            .computeIfAbsent(entry.getKey(), id -> new ArrayList<>())
                            .add(new SuppressedDecision(decision.reason(), suppressedBy));
                }
            }
        }

        var savedScores = playerScoreRepository.saveAll(List.copyOf(scoresByPlayer.values()));
        Map<UUID, PlayerScore> savedByPlayer =
                savedScores.stream().collect(Collectors.toMap(PlayerScore::playerId, Function.identity()));

        eraScoreRepository.recordAll(
                command.gameId(),
                command.eraNumber(),
                context.players().stream()
                        .collect(Collectors.toMap(
                                PlayerFaction::playerId,
                                player -> totalOf(savedByPlayer, player.playerId())
                                        - initialTotals.getOrDefault(player.playerId(), 0))));

        var updates = context.players().stream()
                .sorted(Comparator.comparing(PlayerFaction::playerId))
                .flatMap(player -> buildUpdates(
                        player.playerId(),
                        player.faction(),
                        savedByPlayer,
                        initialTotals,
                        creditedByPlayer.getOrDefault(player.playerId(), List.of()),
                        suppressedByPlayer.getOrDefault(player.playerId(), List.of()))
                        .stream())
                .toList();

        var scoresUpdated = new ScoresUpdated(command.gameId(), command.eraNumber(), updates);

        sagaHandoffPublisher.publish(
                scoringEventPublisher::publish,
                DomainEventEnvelope.create(
                        command.gameId(),
                        PlayerScore.AGGREGATE_TYPE,
                        command.gameId(),
                        DomainEventEnvelope.SCHEMA_VERSION_V1,
                        scoresUpdated,
                        clock));
    }

    private static int totalOf(Map<UUID, PlayerScore> savedByPlayer, UUID playerId) {
        var score = savedByPlayer.get(playerId);
        return score != null ? score.totalScore() : 0;
    }

    /** The player's credited entry, then one zero-point entry per suppressed occurrence in scoring order. */
    private static List<ScoresUpdated.ScoreUpdate> buildUpdates(
            UUID playerId,
            Faction faction,
            Map<UUID, PlayerScore> savedByPlayer,
            Map<UUID, Integer> initialTotals,
            List<PlayerScoreDecision> credited,
            List<SuppressedDecision> suppressed) {
        int newTotal = totalOf(savedByPlayer, playerId);
        var updates = new ArrayList<ScoresUpdated.ScoreUpdate>();
        if (credited.isEmpty()) {
            updates.add(new ScoresUpdated.ScoreUpdate(playerId, faction, 0, "NO_SCORE_CHANGE", newTotal));
        } else {
            int pointsDelta = newTotal - initialTotals.getOrDefault(playerId, 0);
            String reason =
                    credited.stream().map(d -> d.reason().name()).sorted().collect(Collectors.joining(","));
            updates.add(new ScoresUpdated.ScoreUpdate(playerId, faction, pointsDelta, reason, newTotal));
        }
        for (var entry : suppressed) {
            updates.add(new ScoresUpdated.ScoreUpdate(
                    playerId,
                    faction,
                    0,
                    entry.reason().name(),
                    entry.suppressedBy().name(),
                    newTotal));
        }
        return updates;
    }

    private record SuppressedDecision(ScoreReason reason, ScoreReason suppressedBy) {}
}
