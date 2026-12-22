package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface StartGameSagaStateJpaRepository extends JpaRepository<StartGameSagaStateJpaEntity, UUID> {

    Optional<StartGameSagaStateJpaEntity> findByGameId(UUID gameId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<StartGameSagaStateJpaEntity> findLockedByGameId(UUID gameId);
}
