package io.github.temporalrift.game.action.infrastructure.adapter.out.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface ParadoxClosureJpaRepository extends JpaRepository<ParadoxClosureJpaEntity, UUID> {
    boolean existsByGameIdAndEraNumber(UUID gameId, int eraNumber);
}
