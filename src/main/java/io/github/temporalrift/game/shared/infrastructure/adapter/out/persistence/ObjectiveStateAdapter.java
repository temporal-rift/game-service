package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@Component
class ObjectiveStateAdapter implements ObjectiveStateRepository {
    private final GameEditionJpaRepository editions;
    private final ObjectMapper json;

    ObjectiveStateAdapter(GameEditionJpaRepository editions, ObjectMapper json) {
        this.editions = editions;
        this.json = json;
    }

    @Override
    public Optional<ObjectiveState> findState(UUID gameId) {
        return editions.findById(gameId).map(this::read);
    }

    @Override
    public Optional<ObjectiveState> lockState(UUID gameId) {
        return editions.lockEdition(gameId).map(this::read);
    }

    private ObjectiveState read(GameEditionJpaEntity edition) {
        return edition.state() == null ? new ObjectiveState() : json.readValue(edition.state(), ObjectiveState.class);
    }

    @Override
    public void saveState(UUID gameId, ObjectiveState state) {
        var edition = editions.findById(gameId).orElseThrow();
        edition.state(json.writeValueAsString(state));
        editions.save(edition);
    }
}
