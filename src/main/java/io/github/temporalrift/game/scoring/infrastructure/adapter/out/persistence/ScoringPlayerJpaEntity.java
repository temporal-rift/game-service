package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence.GamePlayerScopedJpaEntity;

@Entity
@Table(name = "scoring_player")
class ScoringPlayerJpaEntity extends GamePlayerScopedJpaEntity {

    @Column(name = "player_name", nullable = false, length = 32)
    private String playerName;

    @Column(name = "seat_number")
    private Integer seatNumber;

    protected ScoringPlayerJpaEntity() {}

    Integer getSeatNumber() {
        return seatNumber;
    }

    void setSeatNumber(Integer seatNumber) {
        this.seatNumber = seatNumber;
    }

    String getPlayerName() {
        return playerName;
    }

    void setPlayerName(String playerName) {
        this.playerName = playerName;
    }
}
