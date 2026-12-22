package io.github.temporalrift.game.session.infrastructure.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.game.session.application.saga.RoundResolutionSettledApplicationEvent;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;

class RoundResolutionSettledKafkaConsumerTest {

    private static final UUID GAME = UUID.randomUUID();
    private static final UUID EVENT = UUID.randomUUID();
    private static final String CONSUMER = "session.round-resolution-settled";
    private final ProcessedEventRepository processed = mock(ProcessedEventRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final RoundResolutionSettledKafkaConsumer consumer = new RoundResolutionSettledKafkaConsumer(
            processed, events, JsonMapper.builder().build(), mock(ObjectiveTimelineIngress.class));

    @Test
    void settlementIsClaimedAndPublishesOnlyItsCoordinate() {
        when(processed.tryMarkProcessed(EVENT, CONSUMER)).thenReturn(true, false);
        var message = message(GAME, 2, "TWO_SLOT");
        consumer.handle(message);
        consumer.handle(message);
        verify(events).publishEvent(new RoundResolutionSettledApplicationEvent(GAME, 1, 2));
    }

    @Test
    void malformedRoundDoesNotPublishSettlement() {
        when(processed.tryMarkProcessed(EVENT, CONSUMER)).thenReturn(true);
        var malformed = message(GAME, 4, "TWO_SLOT");
        assertThatThrownBy(() -> consumer.handle(malformed)).isInstanceOf(IllegalArgumentException.class);
        verifyNoInteractions(events);
    }

    @Test
    void mismatchedGameHeaderDoesNotAdvanceASeparateGame() {
        when(processed.tryMarkProcessed(EVENT, CONSUMER)).thenReturn(true);
        consumer.handle(message(UUID.randomUUID(), 1, "TWO_SLOT"));
        verifyNoInteractions(events);
    }

    private static Message<Object> message(UUID gameId, int round, String mode) {
        var json = """
                {"gameId":"%s","eraNumber":1,"roundNumber":%d,"actionMode":"%s"}
                """.formatted(gameId, round, mode);
        return MessageBuilder.withPayload((Object) json.getBytes(StandardCharsets.UTF_8))
                .setHeader("eventType", "RoundResolutionSettled")
                .setHeader("eventId", EVENT.toString())
                .setHeader("gameId", GAME.toString())
                .setHeader("version", "1")
                .build();
    }
}
