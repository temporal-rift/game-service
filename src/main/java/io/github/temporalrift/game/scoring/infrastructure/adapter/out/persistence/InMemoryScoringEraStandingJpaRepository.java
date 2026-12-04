package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition.key;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryScoringEraStandingJpaRepository extends InMemoryJpaRepository<ScoringEraStandingJpaEntity, UUID>
        implements ScoringEraStandingJpaRepository {

    InMemoryScoringEraStandingJpaRepository(InMemoryDatabase database) {
        super(
                database,
                TableDefinition.<UUID, ScoringEraStandingJpaEntity>of(
                                "scoring_era_standing", ScoringEraStandingJpaEntity::getId)
                        .unique(
                                "game_era_player",
                                standing ->
                                        key(standing.getGameId(), standing.getEraNumber(), standing.getPlayerId())));
    }

    @Override
    public List<ScoringEraStandingJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber) {
        return findMatching(standing -> standing.getGameId().equals(gameId) && standing.getEraNumber() == eraNumber);
    }

    @Override
    public List<ScoringEraStandingJpaEntity> findAllByGameId(UUID gameId) {
        return findMatching(standing -> standing.getGameId().equals(gameId));
    }
}
