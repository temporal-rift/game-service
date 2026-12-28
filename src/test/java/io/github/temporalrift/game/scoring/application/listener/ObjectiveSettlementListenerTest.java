package io.github.temporalrift.game.scoring.application.listener;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

class ObjectiveSettlementListenerTest {
    @Test
    void queuesSnapshotBeforeSagaNotificationAndIgnoresRetry() {
        var ledgers = mock(ObjectiveLedgerRepository.class);
        var events = mock(ScoringEventPublisher.class);
        var publisher = mock(ApplicationEventPublisher.class);
        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        var listener = new ObjectiveSettlementListener(ledgers, events, publisher, clock);
        var game = UUID.randomUUID();
        var player = UUID.randomUUID();
        var era = new ObjectiveEraSettled(game, 1, 1, List.of(player), Set.of());
        var result = new ObjectiveMarksBanked(game, 1, List.of(new ObjectiveMarksBanked.Mark(player, 0, 0)));
        given(ledgers.append(era)).willReturn(Optional.of(result)).willReturn(Optional.empty());
        listener.bank(era);
        listener.bank(era);
        var order = inOrder(events, publisher);
        order.verify(events)
                .publish(argThat(event -> event.gameId().equals(game)
                        && event.occurredAt().equals(Instant.EPOCH)
                        && event.payload().equals(result)));
        order.verify(publisher).publishEvent(new EraScored(result, 1));
        order.verifyNoMoreInteractions();
    }
}
