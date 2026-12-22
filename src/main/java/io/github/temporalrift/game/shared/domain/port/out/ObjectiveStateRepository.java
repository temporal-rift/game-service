package io.github.temporalrift.game.shared.domain.port.out;

import java.util.Optional;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ObjectiveState;

public interface ObjectiveStateRepository {
    Optional<ObjectiveState> findState(UUID gameId);

    Optional<ObjectiveState> lockState(UUID gameId);

    void saveState(UUID gameId, ObjectiveState state);
}
