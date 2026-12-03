package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.github.temporalrift.game.scoring.domain.placement.EraStanding;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence.GamePlayerScopedJpaEntity;

@Entity
@Table(name = "scoring_era_standing")
class ScoringEraStandingJpaEntity extends GamePlayerScopedJpaEntity {

    @Column(name = "era_number", nullable = false)
    private int eraNumber;

    @Column(name = "seat_number")
    private Integer seatNumber;

    @Column(name = "era_score", nullable = false)
    private int eraScore;

    @Column(name = "eligible", nullable = false)
    private boolean eligible;

    @Column(name = "award_numerator", nullable = false)
    private int awardNumerator;

    @Column(name = "award_denominator", nullable = false)
    private int awardDenominator;

    @Column(name = "match_points_numerator", nullable = false)
    private int matchPointsNumerator;

    @Column(name = "match_points_denominator", nullable = false)
    private int matchPointsDenominator;

    protected ScoringEraStandingJpaEntity() {}

    static ScoringEraStandingJpaEntity fromDomain(UUID gameId, int eraNumber, EraStanding standing) {
        var entity = new ScoringEraStandingJpaEntity();
        entity.setId(UUID.randomUUID());
        entity.setGameId(gameId);
        entity.setPlayerId(standing.playerId());
        entity.eraNumber = eraNumber;
        entity.seatNumber = standing.seatNumber();
        entity.eraScore = standing.eraScore();
        entity.eligible = standing.eligible();
        entity.awardNumerator = standing.eraAward().numerator();
        entity.awardDenominator = standing.eraAward().denominator();
        entity.matchPointsNumerator = standing.matchPoints().numerator();
        entity.matchPointsDenominator = standing.matchPoints().denominator();
        return entity;
    }

    EraStanding toDomain() {
        return new EraStanding(
                getPlayerId(),
                seatNumber,
                eraScore,
                eligible,
                new MatchPoints(awardNumerator, awardDenominator),
                new MatchPoints(matchPointsNumerator, matchPointsDenominator));
    }

    int getEraNumber() {
        return eraNumber;
    }

    Integer getSeatNumber() {
        return seatNumber;
    }
}
