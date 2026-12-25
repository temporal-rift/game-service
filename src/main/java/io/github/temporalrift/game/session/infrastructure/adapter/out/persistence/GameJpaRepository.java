package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface GameJpaRepository extends JpaRepository<GameJpaEntity, UUID> {

    boolean existsByStatusAndActionMode(String status, String actionMode);

    boolean existsByStatusAndObjectiveMarkRulesIsNull(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<GameJpaEntity> findLockedById(UUID id);
}
