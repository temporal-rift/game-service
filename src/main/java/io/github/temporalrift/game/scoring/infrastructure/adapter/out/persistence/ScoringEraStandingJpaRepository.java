package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ScoringEraStandingJpaRepository extends JpaRepository<ScoringEraStandingJpaEntity, UUID> {

    List<ScoringEraStandingJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber);

    List<ScoringEraStandingJpaEntity> findAllByGameId(UUID gameId);
}
