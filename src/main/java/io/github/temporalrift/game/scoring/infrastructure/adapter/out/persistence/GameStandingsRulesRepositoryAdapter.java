package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.placement.GameStandingsRules;
import io.github.temporalrift.game.scoring.domain.port.out.GameStandingsRulesRepository;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

@Component
class GameStandingsRulesRepositoryAdapter implements GameStandingsRulesRepository {

    private static final String GAME_ID_REQUIRED = "gameId must not be null";

    private final ScoringGameStandingsRulesJpaRepository jpaRepository;

    GameStandingsRulesRepositoryAdapter(ScoringGameStandingsRulesJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public void recordIfAbsent(UUID gameId, GameStandingsRules rules) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        Objects.requireNonNull(rules, "rules must not be null");
        var awards = rules.placesEras()
                ? rules.awards().stream().map(String::valueOf).collect(Collectors.joining(","))
                : null;
        jpaRepository.insertIfAbsent(gameId, rules.format().name(), awards);
    }

    @Override
    public GameStandingsRules find(UUID gameId) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        return jpaRepository
                .findById(gameId)
                .map(entity -> new GameStandingsRules(
                        StandingsFormat.valueOf(entity.getStandingsFormat()), awards(entity.getPlacementAwards())))
                .orElse(GameStandingsRules.TOTAL);
    }

    private static List<Integer> awards(String stored) {
        if (stored == null || stored.isEmpty()) {
            return List.of();
        }
        return Arrays.stream(stored.split(",")).map(Integer::valueOf).toList();
    }
}
