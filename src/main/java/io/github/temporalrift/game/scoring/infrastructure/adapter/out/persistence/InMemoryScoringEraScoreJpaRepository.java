package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition.key;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryScoringEraScoreJpaRepository extends InMemoryJpaRepository<ScoringEraScoreJpaEntity, UUID>
        implements ScoringEraScoreJpaRepository {

    InMemoryScoringEraScoreJpaRepository(InMemoryDatabase database) {
        super(
                database,
                TableDefinition.<UUID, ScoringEraScoreJpaEntity>of("scoring_era_score", ScoringEraScoreJpaEntity::getId)
                        .unique(
                                "game_era_player",
                                score -> key(score.getGameId(), score.getEraNumber(), score.getPlayerId())));
    }

    @Override
    public List<ScoringEraScoreJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber) {
        return findMatching(score -> score.getGameId().equals(gameId) && score.getEraNumber() == eraNumber);
    }
}
