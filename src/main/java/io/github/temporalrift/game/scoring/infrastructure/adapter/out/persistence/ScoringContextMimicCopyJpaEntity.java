package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence.GameEraScopedJpaEntity;

/** What one Mimic copied at its round's close, as the timeline reported it. */
@Entity
@Table(name = "scoring_context_mimic_copy")
class ScoringContextMimicCopyJpaEntity extends GameEraScopedJpaEntity {

    @Column(name = "round_number", nullable = false)
    private int roundNumber;

    @Column(name = "player_id", nullable = false)
    private UUID playerId;

    @Column(name = "target_event_id", nullable = false)
    private UUID targetEventId;

    @Column(name = "target_outcome_id", nullable = false)
    private UUID targetOutcomeId;

    @Column(name = "copied", nullable = false)
    private boolean copied;

    @Column(name = "took_effect", nullable = false)
    private boolean tookEffect;

    protected ScoringContextMimicCopyJpaEntity() {}

    int getRoundNumber() {
        return roundNumber;
    }

    void setRoundNumber(int roundNumber) {
        this.roundNumber = roundNumber;
    }

    UUID getPlayerId() {
        return playerId;
    }

    void setPlayerId(UUID playerId) {
        this.playerId = playerId;
    }

    UUID getTargetEventId() {
        return targetEventId;
    }

    void setTargetEventId(UUID targetEventId) {
        this.targetEventId = targetEventId;
    }

    UUID getTargetOutcomeId() {
        return targetOutcomeId;
    }

    void setTargetOutcomeId(UUID targetOutcomeId) {
        this.targetOutcomeId = targetOutcomeId;
    }

    boolean isCopied() {
        return copied;
    }

    void setCopied(boolean copied) {
        this.copied = copied;
    }

    boolean isTookEffect() {
        return tookEffect;
    }

    void setTookEffect(boolean tookEffect) {
        this.tookEffect = tookEffect;
    }
}
