package io.github.temporalrift.game.action.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryParadoxClosureJpaRepository extends InMemoryJpaRepository<ParadoxClosureJpaEntity, UUID>
        implements ParadoxClosureJpaRepository {
    InMemoryParadoxClosureJpaRepository(InMemoryDatabase database) {
        super(
                database,
                TableDefinition.<UUID, ParadoxClosureJpaEntity>of(
                                "paradox_resolution_closure", ParadoxClosureJpaEntity::getId)
                        .unique("game_era", row -> List.of(row.getGameId(), row.getEraNumber())));
    }

    @Override
    public boolean existsByGameIdAndEraNumber(UUID gameId, int eraNumber) {
        return findFirst(row -> row.getGameId().equals(gameId) && row.getEraNumber() == eraNumber)
                .isPresent();
    }
}
