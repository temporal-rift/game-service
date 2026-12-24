package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository.Receipt;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;

/**
 * The era's terminal resolution barrier: the timeline's per-event terminal states, stored once per era, and the
 * questions the scoring context asks of them.
 */
@Component
class EraResolutionBarrierStore {

    private final ScoringTimelineResolutionBarrierJpaRepository resolutionBarrierJpaRepository;
    private final ObjectMapper objectMapper;
    private final ProcessedEventRepository claims;
    private final ScoringEraCompletionJpaRepository completions;

    EraResolutionBarrierStore(
            ScoringTimelineResolutionBarrierJpaRepository resolutionBarrierJpaRepository,
            ObjectMapper objectMapper,
            ProcessedEventRepository claims,
            ScoringEraCompletionJpaRepository completions) {
        this.claims = claims;
        this.completions = completions;
        this.resolutionBarrierJpaRepository = resolutionBarrierJpaRepository;
        this.objectMapper = objectMapper;
    }

    boolean claimed(UUID id) {
        return claims.hasProcessed(id, EraScoringContextRepository.TIMELINE_CONSUMER);
    }

    boolean scored(UUID gameId, int era) {
        return completions.existsById(new GameEraKey(gameId, era));
    }

    void requireUnscored(UUID gameId, int era, UUID envelopeId) {
        if (scored(gameId, era)) {
            throw new IllegalStateException(
                    "Chain receipt after scoring. Reconcile game " + gameId + " era " + era + " event " + envelopeId);
        }
    }

    void save(EraResolutionCompleted resolution) {
        resolutionBarrierJpaRepository.insertIfAbsent(
                UUID.randomUUID(),
                resolution.gameId(),
                resolution.eraNumber(),
                objectMapper.writeValueAsString(resolution));
    }

    List<UUID> chainFactEventIds(UUID gameId, int eraNumber) {
        return resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .map(EraResolutionCompleted::chainFactEventIds)
                .orElse(null);
    }

    boolean missingActionFacts(UUID gameId, int eraNumber, boolean requireCopy) {
        var resolution = resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .orElseThrow();
        return missing(resolution.actionFactEventIds(), Receipt.ACTION.consumer(gameId, eraNumber))
                || (requireCopy && missing(resolution.mimicCopyEventIds(), Receipt.MIMIC.consumer(gameId, eraNumber)));
    }

    private boolean missing(List<UUID> ids, String consumer) {
        return ids != null && ids.stream().anyMatch(id -> !claims.hasProcessed(id, consumer));
    }

    boolean isCompleted(UUID gameId, int eraNumber) {
        return resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .isPresent();
    }

    List<PendingEraScoringCompletion> findResolvedErasNotYetScored() {
        return resolutionBarrierJpaRepository.findResolvedErasNotYetScored().stream()
                .map(row -> new PendingEraScoringCompletion(row.getGameId(), row.getEraNumber()))
                .toList();
    }

    /** The era's terminal resolutions; empty until the barrier is stored. */
    List<EraResolutionCompleted.TerminalResolution> terminalResolutions(UUID gameId, int eraNumber) {
        return resolutionBarrierJpaRepository
                .findByGameIdAndEraNumber(gameId, eraNumber)
                .map(ScoringTimelineResolutionBarrierJpaEntity::payload)
                .map(EraResolutionCompleted::terminalResolutions)
                .orElse(List.of());
    }

    Set<UUID> terminalEventIds(UUID gameId, int eraNumber, EraResolutionCompleted.TerminalState state) {
        return terminalResolutions(gameId, eraNumber).stream()
                .filter(resolution -> resolution.terminalState() == state)
                .map(EraResolutionCompleted.TerminalResolution::eventId)
                .collect(Collectors.toUnmodifiableSet());
    }
}
