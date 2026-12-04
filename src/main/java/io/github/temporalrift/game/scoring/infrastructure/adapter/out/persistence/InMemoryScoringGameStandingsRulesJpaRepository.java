package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition.key;

import java.util.UUID;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryScoringGameStandingsRulesJpaRepository
        extends InMemoryJpaRepository<ScoringGameStandingsRulesJpaEntity, UUID>
        implements ScoringGameStandingsRulesJpaRepository {

    private static final String TABLE = "scoring_game_standings_rules";

    InMemoryScoringGameStandingsRulesJpaRepository(InMemoryDatabase database) {
        super(database, TableDefinition.of(TABLE, ScoringGameStandingsRulesJpaEntity::getGameId));
    }

    @Override
    public void insertIfAbsent(UUID gameId, String standingsFormat, String placementAwards) {
        lockForUpsert(key(TABLE, gameId));
        if (findById(gameId).isEmpty()) {
            save(new ScoringGameStandingsRulesJpaEntity(gameId, standingsFormat, placementAwards));
        }
    }
}
