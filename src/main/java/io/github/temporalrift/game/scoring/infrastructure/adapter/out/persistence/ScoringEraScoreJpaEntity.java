package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence.GamePlayerScopedJpaEntity;

@Entity
@Table(name = "scoring_era_score")
class ScoringEraScoreJpaEntity extends GamePlayerScopedJpaEntity {

    @Column(name = "era_number", nullable = false)
    private int eraNumber;

    @Column(name = "era_score", nullable = false)
    private int eraScore;

    protected ScoringEraScoreJpaEntity() {}

    int getEraNumber() {
        return eraNumber;
    }

    void setEraNumber(int eraNumber) {
        this.eraNumber = eraNumber;
    }

    int getEraScore() {
        return eraScore;
    }

    void setEraScore(int eraScore) {
        this.eraScore = eraScore;
    }
}
