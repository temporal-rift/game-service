package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

interface LobbyJpaRepository extends JpaRepository<LobbyJpaEntity, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<LobbyJpaEntity> findLockedById(UUID id);

    Optional<LobbyJpaEntity> findByJoinCode(String joinCode);
}
