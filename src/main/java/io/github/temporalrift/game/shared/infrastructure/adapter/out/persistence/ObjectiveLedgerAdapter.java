package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@Component
class ObjectiveLedgerAdapter implements ObjectiveLedgerRepository {
    private final GameEditionJpaRepository editions;
    private final ObjectMapper json;

    ObjectiveLedgerAdapter(GameEditionJpaRepository editions, ObjectMapper json) {
        this.editions = editions;
        this.json = json;
    }

    @Override
    public Optional<ObjectiveLedger> findLedger(UUID gameId) {
        return editions.findById(gameId).map(this::read);
    }

    @Override
    public Optional<ObjectiveMarksBanked> append(ObjectiveEraSettled era) {
        var row = editions.lockEdition(era.gameId()).orElseThrow();
        var current = read(row);
        if (current.history().size() >= era.eraNumber()) {
            return Optional.empty();
        }
        var updated = current.bank(era, ObjectiveMarkRules.valueOf(row.getEdition()));
        row.ledger(json.writeValueAsString(updated));
        editions.save(row);
        return Optional.of(updated.history().getLast());
    }

    private ObjectiveLedger read(GameEditionJpaEntity row) {
        return row.ledger() == null
                ? new ObjectiveLedger(List.of())
                : json.readValue(row.ledger(), ObjectiveLedger.class);
    }
}
