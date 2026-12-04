package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "scoring_game_standings_rules")
class ScoringGameStandingsRulesJpaEntity {

    @Id
    @Column(name = "game_id", nullable = false)
    private UUID gameId;

    @Column(name = "standings_format", nullable = false)
    private String standingsFormat;

    /** Comma-separated awards in place order; null unless the format is era placement. */
    @Column(name = "placement_awards")
    private String placementAwards;

    protected ScoringGameStandingsRulesJpaEntity() {}

    ScoringGameStandingsRulesJpaEntity(UUID gameId, String standingsFormat, String placementAwards) {
        this.gameId = gameId;
        this.standingsFormat = standingsFormat;
        this.placementAwards = placementAwards;
    }

    UUID getGameId() {
        return gameId;
    }

    String getStandingsFormat() {
        return standingsFormat;
    }

    String getPlacementAwards() {
        return placementAwards;
    }
}
