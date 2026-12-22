package io.github.temporalrift.game.shared.domain.port.out;

import java.util.Optional;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;

public interface ObjectiveLedgerRepository {
    /** Absent for legacy games, present even before the first objective settlement. */
    Optional<ObjectiveLedger> findLedger(UUID gameId);

    /** Locks the edition until commit and returns only a newly banked snapshot. */
    Optional<ObjectiveMarksBanked> append(ObjectiveEraSettled era);
}
