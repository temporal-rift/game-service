package io.github.temporalrift.game.session.domain.port.out;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;

public interface EraSagaScoresUpdatedInboxRepository {

    void save(ScoresUpdated event);

    /** @return every recorded {@code ScoresUpdated} whose era saga is still at {@code WAITING_SCORES}. */
    List<ScoresUpdated> findRecordedButNotAdvanced();

    /** @return the recorded {@code ScoresUpdated} of the game's era, if any. */
    Optional<ScoresUpdated> find(UUID gameId, int eraNumber);
}
