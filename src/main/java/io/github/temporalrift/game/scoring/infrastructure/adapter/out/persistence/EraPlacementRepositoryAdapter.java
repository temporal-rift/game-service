package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;

@Component
class EraPlacementRepositoryAdapter implements EraScoreRepository, EraStandingRepository {

    private static final String GAME_ID_REQUIRED = "gameId must not be null";

    private static final Comparator<EraStanding> TABLE_ORDER = Comparator.comparing(
                    EraStanding::seatNumber, Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(EraStanding::playerId);

    private final ScoringEraScoreJpaRepository eraScoreJpaRepository;
    private final ScoringEraStandingJpaRepository eraStandingJpaRepository;

    EraPlacementRepositoryAdapter(
            ScoringEraScoreJpaRepository eraScoreJpaRepository,
            ScoringEraStandingJpaRepository eraStandingJpaRepository) {
        this.eraScoreJpaRepository = eraScoreJpaRepository;
        this.eraStandingJpaRepository = eraStandingJpaRepository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordAll(UUID gameId, int eraNumber, Map<UUID, Integer> eraScores) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        Objects.requireNonNull(eraScores, "eraScores must not be null");
        eraScoreJpaRepository.saveAll(eraScores.entrySet().stream()
                .map(entry -> {
                    var entity = new ScoringEraScoreJpaEntity();
                    entity.setId(UUID.randomUUID());
                    entity.setGameId(gameId);
                    entity.setPlayerId(entry.getKey());
                    entity.setEraNumber(eraNumber);
                    entity.setEraScore(entry.getValue());
                    return entity;
                })
                .toList());
    }

    @Override
    public Map<UUID, Integer> findEraScores(UUID gameId, int eraNumber) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        return eraScoreJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .collect(Collectors.toUnmodifiableMap(
                        ScoringEraScoreJpaEntity::getPlayerId, ScoringEraScoreJpaEntity::getEraScore));
    }

    @Override
    public List<EraStanding> findEra(UUID gameId, int eraNumber) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        return eraStandingJpaRepository.findAllByGameIdAndEraNumber(gameId, eraNumber).stream()
                .map(ScoringEraStandingJpaEntity::toDomain)
                .sorted(TABLE_ORDER)
                .toList();
    }

    @Override
    public Map<Integer, List<EraStanding>> findAll(UUID gameId) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        var byEra = eraStandingJpaRepository.findAllByGameId(gameId).stream()
                .collect(Collectors.groupingBy(
                        ScoringEraStandingJpaEntity::getEraNumber,
                        TreeMap::new,
                        Collectors.mapping(ScoringEraStandingJpaEntity::toDomain, Collectors.toList())));
        byEra.values().forEach(standings -> standings.sort(TABLE_ORDER));
        return byEra;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void saveEra(UUID gameId, int eraNumber, List<EraStanding> standings) {
        Objects.requireNonNull(gameId, GAME_ID_REQUIRED);
        Objects.requireNonNull(standings, "standings must not be null");
        eraStandingJpaRepository.saveAll(standings.stream()
                .map(standing -> ScoringEraStandingJpaEntity.fromDomain(gameId, eraNumber, standing))
                .toList());
    }
}
