package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition.key;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryScoringContextClearedLinkJpaRepository
        extends InMemoryJpaRepository<ScoringContextClearedLinkJpaEntity, UUID>
        implements ScoringContextClearedLinkJpaRepository {

    InMemoryScoringContextClearedLinkJpaRepository(InMemoryDatabase database) {
        super(
                database,
                TableDefinition.<UUID, ScoringContextClearedLinkJpaEntity>of(
                                "scoring_context_cleared_link", ScoringContextClearedLinkJpaEntity::getId)
                        .unique(
                                "game_era_chain_target",
                                link -> key(
                                        link.getGameId(),
                                        link.getEraNumber(),
                                        link.getChainId(),
                                        link.getEventId(),
                                        link.getOutcomeId())));
    }

    @Override
    public List<ScoringContextClearedLinkJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber) {
        return findMatching(link -> link.getGameId().equals(gameId) && link.getEraNumber() == eraNumber);
    }

    @Override
    public void acknowledge(UUID id, ChainLinkInvalidated link) {
        var entity = new ScoringContextClearedLinkJpaEntity();
        entity.setId(id);
        entity.setGameId(link.gameId());
        entity.setEraNumber(link.eraNumber());
        entity.setPlayerId(link.playerId());
        entity.setChainId(link.chainId());
        entity.setEventId(link.invalidatedEventId());
        entity.setOutcomeId(link.invalidatedOutcomeId());
        if (!insertRowIfAbsent(entity)) {
            var existing = findFirstForUpdate(row -> row.getGameId().equals(link.gameId())
                            && row.getEraNumber() == link.eraNumber()
                            && row.getChainId().equals(link.chainId())
                            && row.getEventId().equals(link.invalidatedEventId())
                            && row.getOutcomeId().equals(link.invalidatedOutcomeId()))
                    .orElseThrow();
            existing.acknowledge(id);
            save(existing);
        }
    }
}
