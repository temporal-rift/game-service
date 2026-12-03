package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ScoringEraScoreJpaRepository extends JpaRepository<ScoringEraScoreJpaEntity, UUID> {

    List<ScoringEraScoreJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber);
}
