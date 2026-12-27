package io.github.temporalrift.game.action.domain.handselection;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.event.HandSelected;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

class HandSelectionTest {
    @ParameterizedTest
    @CsvSource({"7,5", "5,4", "8,5", "9,6"})
    void playerSelection_keepsExactlyTheRequestedPendingCards(int deal, int keep) {
        var selection = selection(Instant.parse("2026-08-14T00:00:10Z"), deal, keep);
        var kept = selection.dealtCards().stream()
                .limit(keep)
                .map(HandDealt.CardInstance::cardInstanceId)
                .collect(Collectors.toSet());
        var resolved = selection.select(kept, Instant.parse("2026-08-14T00:00:00Z"));
        assertThat(resolved.selectedCards())
                .extracting(HandDealt.CardInstance::cardInstanceId)
                .containsExactlyInAnyOrderElementsOf(kept);
        assertThat(resolved.selectionOrigin()).isEqualTo(HandSelected.SelectionOrigin.PLAYER);
    }

    @ParameterizedTest
    @CsvSource({"7,5,21,2", "5,4,5,1", "8,5,56,6", "9,6,84,6", "5,5,1,1"})
    void everySubsetHasEqualMultiplicity(int deal, int keep, int subsets, int multiplicity) {
        var selection = selection(Instant.EPOCH, deal, keep);
        var counts = new HashMap<List<HandDealt.CardInstance>, Integer>();
        for (int path = 0; path < subsets * multiplicity; path++) {
            // Enumerate each ordered discard sequence exactly once.
            int[] draws = new int[deal - keep];
            int remaining = path;
            for (int i = 0; i < draws.length; i++) {
                draws[i] = remaining % (deal - i);
                remaining /= deal - i;
            }
            var resolved = selection.selectRandomOnExpiry(Instant.EPOCH, new SequenceRandomGenerator(draws));
            assertThat(resolved.selectionOrigin()).isEqualTo(HandSelected.SelectionOrigin.TIMEOUT_RANDOM);
            assertThat(resolved.selectedCards()).hasSize(keep).doesNotHaveDuplicates();
            assertThat(selection.dealtCards()).containsSubsequence(resolved.selectedCards());
            counts.merge(resolved.selectedCards(), 1, Integer::sum);
        }
        assertThat(counts).hasSize(subsets);
        assertThat(counts.values()).containsOnly(multiplicity);
    }

    @ParameterizedTest
    @CsvSource({"5,6", "7,3", "7,7"})
    void impossibleTargetIsRejectedWhenOpening(int deal, int keep) {
        assertThatThrownBy(() -> selection(Instant.EPOCH, deal, keep)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fiveValidIdsCannotResolveAnOfferRequiringSix() {
        var selection = selection(Instant.MAX, 8, 6);
        var five = selection.dealtCards().stream()
                .limit(5)
                .map(HandDealt.CardInstance::cardInstanceId)
                .collect(Collectors.toSet());
        assertThatThrownBy(() -> selection.select(five, Instant.EPOCH))
                .isInstanceOf(InvalidHandSelectionException.class);
    }

    @Test
    void invalidPlayerSelection_isRejected() {
        var selection = selection(Instant.parse("2026-08-14T00:00:10Z"));
        var invalidSelection = Set.of(UUID.randomUUID());

        assertThatThrownBy(() -> selection.select(invalidSelection, Instant.EPOCH))
                .isInstanceOf(InvalidHandSelectionException.class);
    }

    @Test
    void expiredOrAlreadyResolvedSelection_cannotResolveTwice() {
        var selection = selection(Instant.EPOCH);
        var invalidSelection = Set.of(UUID.randomUUID());

        assertThatThrownBy(() -> selection.select(invalidSelection, Instant.EPOCH))
                .isInstanceOf(HandSelectionNotOpenException.class);
        var resolved = selection.selectRandomOnExpiry(Instant.EPOCH, new SequenceRandomGenerator(0, 0));
        assertThat(resolved.selectRandomOnExpiry(Instant.EPOCH, new SequenceRandomGenerator()))
                .isSameAs(resolved);
    }

    private static HandSelection selection(Instant expiresAt) {
        return selection(expiresAt, 7, 5);
    }

    private static HandSelection selection(Instant expiresAt, int size, int keep) {
        var cards = IntStream.rangeClosed(1, size)
                .mapToObj(slot -> new HandDealt.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I, slot))
                .toList();
        return HandSelection.open(new HandDealt(UUID.randomUUID(), 1, UUID.randomUUID(), expiresAt, keep, cards));
    }

    private static final class SequenceRandomGenerator implements RandomGenerator {
        private final int[] values;
        private int index;

        private SequenceRandomGenerator(int... values) {
            this.values = values;
        }

        @Override
        public long nextLong() {
            return nextInt(Integer.MAX_VALUE);
        }

        @Override
        public int nextInt(int bound) {
            return values[index++] % bound;
        }
    }
}
