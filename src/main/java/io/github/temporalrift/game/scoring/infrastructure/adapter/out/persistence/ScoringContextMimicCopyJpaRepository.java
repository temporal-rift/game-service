package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;

interface ScoringContextMimicCopyJpaRepository extends JpaRepository<ScoringContextMimicCopyJpaEntity, UUID> {

    List<ScoringContextMimicCopyJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber);

    // One Mimic per player, round and target: a redelivered fact keeps the first row.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
                    INSERT INTO scoring_context_mimic_copy
                        (id, game_id, era_number, round_number, player_id, target_event_id, target_outcome_id,
                         copied, took_effect)
                    VALUES (:id, :#{#copy.gameId}, :#{#copy.eraNumber}, :#{#copy.roundNumber},
                            :#{#copy.mimickingPlayerId}, :#{#copy.targetEventId}, :#{#copy.targetOutcomeId},
                            :#{#copy.copied}, :#{#copy.tookEffect})
                    ON CONFLICT (game_id, era_number, round_number, player_id, target_event_id, target_outcome_id)
                    DO NOTHING
                    """, nativeQuery = true)
    void insertIfAbsent(@Param("id") UUID id, @Param("copy") MimicCopyResolved copy);
}
