package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;

@Component
class GameEditionRepositoryAdapter implements GameEditionRepository {
    private final GameEditionJpaRepository repository;

    GameEditionRepositoryAdapter(GameEditionJpaRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordIfAbsent(UUID gameId, ObjectiveMarkRules edition) {
        repository.insertIfAbsent(gameId, edition.name());
    }

    @Override
    public Optional<ObjectiveMarkRules> find(UUID gameId) {
        return repository.findById(gameId).map(row -> ObjectiveMarkRules.valueOf(row.getEdition()));
    }
}
