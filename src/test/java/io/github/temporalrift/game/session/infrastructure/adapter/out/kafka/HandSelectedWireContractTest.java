package io.github.temporalrift.game.session.infrastructure.adapter.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.UUID;
import java.util.stream.IntStream;

import jakarta.validation.Validation;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;

import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.event.HandSelected;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

class HandSelectedWireContractTest {
    @ParameterizedTest
    @ValueSource(ints = {4, 5, 6})
    void privateDealCarriesTheIssuedCountEvenForEqualOfferSizes(int count) {
        var cards = IntStream.rangeClosed(1, 7)
                .mapToObj(slot -> new HandDealt.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I, slot))
                .toList();
        var event = new HandDealt(UUID.randomUUID(), 1, UUID.randomUUID(), Instant.EPOCH, count, cards);

        var wire = Mappers.getMapper(SessionEventWireMapper.class).toWire(event);

        assertThat(wire.requiredSelectionCount()).isEqualTo(count);
        assertThat(wire.cards()).hasSize(7);
        assertThat(wire.playerId()).isEqualTo(event.playerId());
    }

    @ParameterizedTest
    @ValueSource(ints = {4, 5, 6})
    void timeoutPreservesOriginalCardIdentitiesAndSlots(int count) {
        var kept = IntStream.rangeClosed(10 - count, 9)
                .mapToObj(slot -> new HandDealt.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I, slot))
                .toList();
        var event = new HandSelected(
                UUID.randomUUID(), 1, UUID.randomUUID(), HandSelected.SelectionOrigin.TIMEOUT_RANDOM, kept);

        var wire = Mappers.getMapper(SessionEventWireMapper.class).toWire(event);

        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(wire)).isEmpty();
        }
        assertThat(wire.cards()).hasSize(count).zipSatisfy(kept, (actual, original) -> {
            assertThat(actual.cardInstanceId()).isEqualTo(original.cardInstanceId());
            assertThat(actual.dealSlot()).isEqualTo(original.dealSlot());
        });
    }
}
