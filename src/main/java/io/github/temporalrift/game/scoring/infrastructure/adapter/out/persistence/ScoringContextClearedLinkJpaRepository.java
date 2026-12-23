package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;

interface ScoringContextClearedLinkJpaRepository extends JpaRepository<ScoringContextClearedLinkJpaEntity, UUID> {

    List<ScoringContextClearedLinkJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber);

    // Keep every distinct receipt while scoring the target once.
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
                    INSERT INTO scoring_context_cleared_link AS current_link
                        (id, game_id, era_number, player_id, chain_id, event_id, outcome_id)
                    VALUES (:id, :#{#link.gameId}, :#{#link.eraNumber}, :#{#link.playerId}, :#{#link.chainId},
                            :#{#link.invalidatedEventId}, :#{#link.invalidatedOutcomeId})
                    ON CONFLICT (game_id, era_number, chain_id, event_id, outcome_id) DO UPDATE
                    SET additional_receipts = array_append(current_link.additional_receipts, EXCLUDED.id)
                    WHERE EXCLUDED.id <> current_link.id AND NOT (EXCLUDED.id = ANY(current_link.additional_receipts))
                    """, nativeQuery = true)
    void acknowledge(@Param("id") UUID id, @Param("link") ChainLinkInvalidated link);
}
