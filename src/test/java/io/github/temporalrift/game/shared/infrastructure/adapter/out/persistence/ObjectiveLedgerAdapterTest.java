package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

class ObjectiveLedgerAdapterTest {
    private final GameEditionJpaRepository editions = mock(GameEditionJpaRepository.class);
    private final ObjectiveLedgerAdapter adapter =
            new ObjectiveLedgerAdapter(editions, JsonMapper.builder().build());
    private final UUID game = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final List<UUID> seats = List.of(player, other);

    @Test
    void reloadRetainsTheOriginalSnapshotAcrossConflictingRetries() {
        var row = new GameEditionJpaEntity(game, ObjectiveMarkRules.FIVE_ERAS.name());
        given(editions.lockEdition(game)).willReturn(Optional.of(row));
        given(editions.findById(game)).willReturn(Optional.of(row));
        assertThat(adapter.findLedger(game).orElseThrow().history()).isEmpty();
        var first = adapter.append(new ObjectiveEraSettled(game, 1, 0, seats, Set.of(player)))
                .orElseThrow();
        var second = adapter.append(new ObjectiveEraSettled(game, 2, 0, seats, Set.of(other)))
                .orElseThrow();
        assertThat(adapter.append(new ObjectiveEraSettled(game, 1, 0, seats, Set.of(other))))
                .isEmpty();
        assertThat(adapter.findLedger(game).orElseThrow().history()).containsExactly(first, second);
        assertThat(second.marks()).containsExactly(new Mark(player, 0, 1), new Mark(other, 1, 1));
        then(editions).should(times(2)).save(row);
    }

    @Test
    void legacyGameHasNoLedgerAndCannotBank() {
        assertThat(adapter.findLedger(game)).isEmpty();
        var request = new ObjectiveEraSettled(game, 1, 0, seats, Set.of());
        assertThatThrownBy(() -> adapter.append(request)).isInstanceOf(java.util.NoSuchElementException.class);
    }
}
