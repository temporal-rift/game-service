package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface GameEditionJpaRepository extends JpaRepository<GameEditionJpaEntity, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from GameEditionJpaEntity e where e.gameId = :gameId")
    Optional<GameEditionJpaEntity> lockEdition(@Param("gameId") UUID gameId);

    @Modifying
    @Query(value = """
            INSERT INTO game_edition (game_id, edition) VALUES (:gameId, :edition)
            ON CONFLICT (game_id) DO NOTHING
            """, nativeQuery = true)
    void insertIfAbsent(@Param("gameId") UUID gameId, @Param("edition") String edition);
}
