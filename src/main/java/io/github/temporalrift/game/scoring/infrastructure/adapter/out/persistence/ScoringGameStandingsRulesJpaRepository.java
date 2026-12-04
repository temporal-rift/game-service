package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ScoringGameStandingsRulesJpaRepository extends JpaRepository<ScoringGameStandingsRulesJpaEntity, UUID> {

    @Modifying
    @Query(value = """
                    INSERT INTO scoring_game_standings_rules (game_id, standings_format, placement_awards)
                    VALUES (:gameId, :standingsFormat, :placementAwards)
                    ON CONFLICT (game_id) DO NOTHING
                    """, nativeQuery = true)
    void insertIfAbsent(
            @Param("gameId") UUID gameId,
            @Param("standingsFormat") String standingsFormat,
            @Param("placementAwards") String placementAwards);
}
