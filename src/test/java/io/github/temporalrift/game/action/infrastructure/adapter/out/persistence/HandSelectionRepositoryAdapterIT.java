package io.github.temporalrift.game.action.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.action.domain.handselection.HandSelection;
import io.github.temporalrift.game.action.domain.port.out.HandSelectionRepository;
import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

@PersistenceIntegrationTest
class HandSelectionRepositoryAdapterIT {

    @Autowired
    HandSelectionRepository repository;

    @Autowired
    TransactionTemplate transactionTemplate;

    @Test
    void createIfAbsent_duplicateDoesNotAbortTheTransactionOrScheduleAnotherSelection() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var selection = selection(gameId, playerId, 6);
        var duplicate = selection(gameId, playerId);
        var anotherPlayer = selection(gameId, UUID.randomUUID());

        transactionTemplate.executeWithoutResult(_ -> {
            assertThat(repository.createIfAbsent(selection)).isTrue();
            assertThat(repository.createIfAbsent(duplicate)).isFalse();
            assertThat(repository.createIfAbsent(anotherPlayer)).isTrue();
        });

        Optional<HandSelection> loaded = transactionTemplate.execute(
                _ -> repository.findByGameIdAndEraNumberAndPlayerIdWithLock(gameId, 1, playerId));

        assertThat(loaded).contains(selection);
        assertThat(loaded.orElseThrow()
                        .selectRandomOnExpiry(Instant.MAX, new java.util.Random(1))
                        .selectedCards())
                .hasSize(6);
    }

    @Test
    void saveAndLoad_roundTripsNonDefaultGradesForDealtAndSelectedCards() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var openSelection = selection(gameId, playerId);
        var selection = openSelection.select(
                openSelection.dealtCards().stream()
                        .limit(5)
                        .map(HandDealt.CardInstance::cardInstanceId)
                        .collect(Collectors.toSet()),
                Instant.EPOCH);

        transactionTemplate.executeWithoutResult(_ -> repository.save(selection));

        Optional<HandSelection> loaded = transactionTemplate.execute(
                _ -> repository.findByGameIdAndEraNumberAndPlayerIdWithLock(gameId, 1, playerId));

        assertThat(loaded).isPresent();
        assertThat(loaded.orElseThrow().dealtCards())
                .extracting(HandDealt.CardInstance::grade)
                .containsOnly(CardGrade.II);
        assertThat(loaded.orElseThrow().selectedCards())
                .extracting(HandDealt.CardInstance::grade)
                .containsOnly(CardGrade.II);
    }

    private static HandSelection selection(UUID gameId, UUID playerId) {
        return selection(gameId, playerId, 5);
    }

    private static HandSelection selection(UUID gameId, UUID playerId, int count) {
        var cards = IntStream.rangeClosed(1, 7)
                .mapToObj(slot -> new HandDealt.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.II, slot))
                .toList();
        return HandSelection.open(
                new HandDealt(gameId, 1, playerId, Instant.parse("2026-08-14T00:01:00Z"), count, cards));
    }
}
