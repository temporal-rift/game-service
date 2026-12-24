package io.github.temporalrift.game.shared.infrastructure.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.messaging.support.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

class EraClosurePayloadTest {
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @ParameterizedTest
    @ValueSource(
            strings = {
                "actionFactEventIds",
                "mimicCopyEventIds",
                "chainFactEventIds",
                "objectiveEvaluations",
                "terminalResolutions"
            })
    void rejectsMissingAndExplicitlyNullLists(String field) {
        var closure = MAPPER.createObjectNode();
        closure.put("gameId", "b0b61de1-3143-4fdb-bf09-d1ab79ac3c7d");
        closure.put("eraNumber", 1);
        closure.putArray("actionFactEventIds");
        closure.putArray("mimicCopyEventIds");
        closure.putArray("chainFactEventIds");
        closure.putArray("objectiveEvaluations");
        closure.putArray("terminalResolutions")
                .addObject()
                .put("eventId", "6e100ff9-5b63-4286-89ce-d482be165f14")
                .put("revealIndex", 0)
                .put("terminalState", "STALLED");
        closure.remove(field);
        var missing =
                MessageBuilder.withPayload(MAPPER.writeValueAsBytes(closure)).build();
        assertThatThrownBy(() -> MessagePayloads.readEraClosure(MAPPER, missing))
                .isInstanceOf(tools.jackson.core.JacksonException.class)
                .hasMessageContaining(field);

        closure.putNull(field);
        var explicitNull =
                MessageBuilder.withPayload(MAPPER.writeValueAsBytes(closure)).build();
        assertThatThrownBy(() -> MessagePayloads.readEraClosure(MAPPER, explicitNull))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("evidence lists");
    }
}
