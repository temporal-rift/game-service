package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;

/**
 * Corrupt correlations and their inversion confirmations, which may arrive in either order: a confirmation that
 * precedes its correlation waits as a pending row that the correlation merges on insert.
 */
@Component
class CorruptCorrelationStore {

    private static final Logger log = LoggerFactory.getLogger(CorruptCorrelationStore.class);

    private final ScoringContextPlayerJpaRepository playerJpaRepository;
    private final ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository;
    private final ScoringContextCorruptPendingConfirmationJpaRepository corruptPendingConfirmationJpaRepository;

    CorruptCorrelationStore(
            ScoringContextPlayerJpaRepository playerJpaRepository,
            ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository,
            ScoringContextCorruptPendingConfirmationJpaRepository corruptPendingConfirmationJpaRepository) {
        this.playerJpaRepository = playerJpaRepository;
        this.corruptCorrelationJpaRepository = corruptCorrelationJpaRepository;
        this.corruptPendingConfirmationJpaRepository = corruptPendingConfirmationJpaRepository;
    }

    /**
     * Serializes the confirm/record pair on the corrupting player's scoring row. The two methods run
     * in separate transactions, so ordering alone still strands a row when they overlap under read
     * committed: each side cannot see the other's uncommitted row. Holding this write lock until
     * commit closes that window; it spans a single row per call, so it cannot deadlock, and the row
     * itself exists since faction assignment, long before any Corrupt can be played.
     */
    private void lockCorruptPlayer(UUID gameId, UUID corruptingPlayerId) {
        playerJpaRepository.findByGameIdAndPlayerIdWithLock(gameId, corruptingPlayerId);
    }

    void recordCorrelation(UUID gameId, int eraNumber, EraActionFactsFinalized.CorruptCorrelationFact correlation) {
        lockCorruptPlayer(gameId, correlation.corruptingPlayerId());
        corruptCorrelationJpaRepository.insertIfAbsent(UUID.randomUUID(), gameId, eraNumber, correlation);
        // A per-round confirmation routinely arrives before the final-round bundle records this row
        // (rounds 1-2 confirm against a correlation written only at round 3 close). Merge any pending
        // confirmation now so the credit is not lost; the pending row is consumed exactly once.
        corruptPendingConfirmationJpaRepository
                .findByGameIdAndEraNumberAndCorruptingPlayerIdAndTargetEventId(
                        gameId, eraNumber, correlation.corruptingPlayerId(), correlation.targetEventId())
                .ifPresent(pending -> {
                    corruptCorrelationJpaRepository.confirmInversionForTarget(
                            gameId,
                            eraNumber,
                            correlation.corruptingPlayerId(),
                            correlation.targetEventId(),
                            pending.isTookEffect());
                    corruptPendingConfirmationJpaRepository.deletePending(
                            gameId, eraNumber, correlation.corruptingPlayerId(), correlation.targetEventId());
                });
    }

    void confirmInversion(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID cardInstanceId, boolean tookEffect) {
        var updated = corruptCorrelationJpaRepository.confirmInversion(
                gameId, eraNumber, corruptingPlayerId, cardInstanceId, tookEffect);
        if (updated == 0) {
            // The confirmation arrived before its correlation row (recordCorrelation) was written — e.g.
            // redelivered ahead of the era's own final-round close. Nothing to update yet; the
            // correlation is not lost (recordCorrelation still inserts it), but this confirmation itself has no
            // row to attach to and is silently dropped, so surface it.
            log.warn(
                    "confirmCorruptInversion found no matching correlation for game {} era {} corrupting player {}"
                            + " card {} — confirmation dropped",
                    gameId,
                    eraNumber,
                    corruptingPlayerId,
                    cardInstanceId);
        }
    }

    void confirmInversionForTarget(
            UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID targetEventId, boolean tookEffect) {
        // Pending-first ordering under the player lock above: the insert precedes the update. If the
        // correlation row already committed, the update applies the value and the pending row is removed
        // again; if not, the pending row waits for recordCorrelation to merge it on insert.
        // Either side may redundantly apply the same value — both writes are idempotent.
        lockCorruptPlayer(gameId, corruptingPlayerId);
        corruptPendingConfirmationJpaRepository.insertIfAbsent(
                UUID.randomUUID(), gameId, eraNumber, corruptingPlayerId, targetEventId, tookEffect);
        var updated = corruptCorrelationJpaRepository.confirmInversionForTarget(
                gameId, eraNumber, corruptingPlayerId, targetEventId, tookEffect);
        if (updated > 0) {
            corruptPendingConfirmationJpaRepository.deletePending(gameId, eraNumber, corruptingPlayerId, targetEventId);
        } else {
            log.debug(
                    "confirmCorruptInversionForTarget stored a pending confirmation for game {} era {}"
                            + " corrupting player {} target event {}",
                    gameId,
                    eraNumber,
                    corruptingPlayerId,
                    targetEventId);
        }
    }
}
