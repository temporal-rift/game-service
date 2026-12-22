package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryGameEditionJpaRepository extends InMemoryJpaRepository<GameEditionJpaEntity, UUID>
        implements GameEditionJpaRepository {
    InMemoryGameEditionJpaRepository(InMemoryDatabase database) {
        super(database, TableDefinition.of("game_edition", GameEditionJpaEntity::getGameId));
    }

    @Override
    public Optional<GameEditionJpaEntity> lockEdition(UUID gameId) {
        return findByIdForUpdate(gameId);
    }

    @Override
    public void insertIfAbsent(UUID gameId, String edition) {
        insertRowIfAbsent(new GameEditionJpaEntity(gameId, edition));
    }
}
