package io.github.temporalrift.game.shared.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.temporalrift.game.shared.domain.model.ObjectiveState.Links;

class WeaverLinksTest {
    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void invalidRevisionCannotBeRestored(long revision) {
        Set<UUID> confirmed = Set.of();
        assertThatThrownBy(() -> new Links(Instant.EPOCH, 0, confirmed, null, revision))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void revisionsTakePrecedenceOverObservationTime() {
        var legacy = new Links(Instant.EPOCH, 0, Set.of(), null, null);
        var latest = new Links(Instant.EPOCH, 0, Set.of(), null, 2L);
        var newerClock = Instant.EPOCH.plusSeconds(1);
        assertThat(new Links(newerClock, 0, Set.of(), null, null).supersedes(legacy))
                .isTrue();
        assertThat(latest.supersedes(legacy)).isTrue();
        assertThat(legacy.supersedes(latest)).isFalse();
        assertThat(new Links(newerClock, 0, Set.of(), null, 1L).supersedes(latest))
                .isFalse();
        assertThat(new Links(newerClock, 0, Set.of(), null, 2L).supersedes(latest))
                .isFalse();
        var conflict = new Links(newerClock, 1, Set.of(UUID.randomUUID()), null, 2L);
        assertThatThrownBy(() -> conflict.supersedes(latest)).isInstanceOf(IllegalArgumentException.class);
    }
}
