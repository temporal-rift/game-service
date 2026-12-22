package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "game_edition")
class GameEditionJpaEntity {
    @Id
    @Column(name = "game_id")
    private UUID gameId;

    @Column(nullable = false)
    private String edition;

    protected GameEditionJpaEntity() {}

    GameEditionJpaEntity(UUID gameId, String edition) {
        this.gameId = gameId;
        this.edition = edition;
    }

    UUID getGameId() {
        return gameId;
    }

    String getEdition() {
        return edition;
    }
}
