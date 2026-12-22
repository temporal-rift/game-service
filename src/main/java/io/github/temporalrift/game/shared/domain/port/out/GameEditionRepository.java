package io.github.temporalrift.game.shared.domain.port.out;

import java.util.Optional;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

public interface GameEditionRepository {
    void recordIfAbsent(UUID gameId, ObjectiveMarkRules edition);

    Optional<ObjectiveMarkRules> find(UUID gameId);
}
