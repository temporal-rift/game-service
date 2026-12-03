package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence.GameEraScopedJpaEntity;

/** A Weaver's pending link that cleared in the era without confirming and was not a miss. */
@Entity
@Table(name = "scoring_context_cleared_link")
class ScoringContextClearedLinkJpaEntity extends GameEraScopedJpaEntity {

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "chain_id", nullable = false)
    private UUID chainId;

    @Column(name = "event_id", nullable = false)
    private UUID eventId;

    @Column(name = "outcome_id", nullable = false)
    private UUID outcomeId;

    protected ScoringContextClearedLinkJpaEntity() {}

    UUID getPlayerId() {
        return playerId;
    }

    void setPlayerId(UUID playerId) {
        this.playerId = playerId;
    }

    UUID getChainId() {
        return chainId;
    }

    void setChainId(UUID chainId) {
        this.chainId = chainId;
    }

    UUID getEventId() {
        return eventId;
    }

    void setEventId(UUID eventId) {
        this.eventId = eventId;
    }

    UUID getOutcomeId() {
        return outcomeId;
    }

    void setOutcomeId(UUID outcomeId) {
        this.outcomeId = outcomeId;
    }
}
