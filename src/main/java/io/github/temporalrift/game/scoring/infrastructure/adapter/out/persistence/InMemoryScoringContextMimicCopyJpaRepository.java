package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition.key;

import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryDatabase;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryJpaRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.InMemoryRepository;
import io.github.temporalrift.game.shared.infrastructure.adapter.out.memory.TableDefinition;

@InMemoryRepository
class InMemoryScoringContextMimicCopyJpaRepository extends InMemoryJpaRepository<ScoringContextMimicCopyJpaEntity, UUID>
        implements ScoringContextMimicCopyJpaRepository {

    InMemoryScoringContextMimicCopyJpaRepository(InMemoryDatabase database) {
        super(
                database,
                TableDefinition.<UUID, ScoringContextMimicCopyJpaEntity>of(
                                "scoring_context_mimic_copy", ScoringContextMimicCopyJpaEntity::getId)
                        .unique(
                                "game_era_round_player_target",
                                copy -> key(
                                        copy.getGameId(),
                                        copy.getEraNumber(),
                                        copy.getRoundNumber(),
                                        copy.getPlayerId(),
                                        copy.getTargetEventId(),
                                        copy.getTargetOutcomeId())));
    }

    @Override
    public List<ScoringContextMimicCopyJpaEntity> findAllByGameIdAndEraNumber(UUID gameId, int eraNumber) {
        return findMatching(copy -> copy.getGameId().equals(gameId) && copy.getEraNumber() == eraNumber);
    }

    @Override
    public void insertIfAbsent(UUID id, MimicCopyResolved copy) {
        var entity = new ScoringContextMimicCopyJpaEntity();
        entity.setId(id);
        entity.setGameId(copy.gameId());
        entity.setEraNumber(copy.eraNumber());
        entity.setRoundNumber(copy.roundNumber());
        entity.setPlayerId(copy.mimickingPlayerId());
        entity.setTargetEventId(copy.targetEventId());
        entity.setTargetOutcomeId(copy.targetOutcomeId());
        entity.setCopied(copy.copied());
        entity.setTookEffect(copy.tookEffect());
        insertRowIfAbsent(entity);
    }
}
