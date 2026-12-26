package io.github.temporalrift.game.action.application.saga;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Random;
import java.util.UUID;
import java.util.random.RandomGenerator;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.action.domain.handselection.HandSelection;
import io.github.temporalrift.game.action.domain.port.out.HandSelectionRepository;
import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.event.HandSelected;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.EntropyCoordinate;
import io.github.temporalrift.game.shared.domain.model.EntropyPurpose;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionEntropy;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@ExtendWith(MockitoExtension.class)
class HandSelectionTimeoutProcessorTest {
    @Mock
    HandSelectionRepository repository;

    @Mock
    ApplicationEventPublisher events;

    @Mock
    RandomGenerator random;

    @Mock
    ExecutionEntropy entropy;

    @Mock
    GameRulesPort rules;

    @Spy
    Clock clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);

    @InjectMocks
    HandSelectionTimeoutProcessor processor;

    @Test
    void resolve_expiredOpenSelection_persistsAndPublishesOneTimeoutResult() {
        var selection = selection();
        given(repository.findByIdWithLock(selection.id())).willReturn(Optional.of(selection));
        given(entropy.generator(EntropyPurpose.HAND_TIMEOUT_SELECTION, timeoutCoordinate(selection)))
                .willReturn(random);
        given(rules.cardsPerHand()).willReturn(6);
        given(random.nextInt(7)).willReturn(0);

        processor.resolve(selection.id());

        var kept = selection.dealtCards().subList(1, 7);
        then(repository).should().save(argThat(saved -> saved.selectedCards().equals(kept)));
        then(events)
                .should()
                .publishEvent(argThat((HandSelected event) -> event.cards().equals(kept)));
    }

    @Test
    void resolve_alreadySelectedSelection_doesNotPublishAgain() {
        var resolved = selection().selectRandomOnExpiry(Instant.EPOCH, new Random(1), 5);
        given(repository.findByIdWithLock(resolved.id())).willReturn(Optional.of(resolved));

        processor.resolve(resolved.id());

        then(repository).should().findByIdWithLock(resolved.id());
        then(repository).shouldHaveNoMoreInteractions();
        then(events).shouldHaveNoInteractions();
    }

    private static EntropyCoordinate timeoutCoordinate(HandSelection selection) {
        return EntropyCoordinate.none().era(selection.eraNumber()).player(selection.playerId());
    }

    private static HandSelection selection() {
        var cards = IntStream.rangeClosed(1, 7)
                .mapToObj(slot -> new HandDealt.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I, slot))
                .toList();
        return HandSelection.open(new HandDealt(UUID.randomUUID(), 1, UUID.randomUUID(), Instant.EPOCH, cards));
    }
}
