package io.github.temporalrift.game.session.infrastructure.adapter.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.game.session.domain.event.WinConditionMet;
import io.github.temporalrift.game.shared.domain.event.GameEnded;

class WinConditionMetWireContractTest {

    // Match the non-null inclusion used by the outbound event publisher.
    private final JsonMapper objectMapper = JsonMapper.builder()
            .changeDefaultPropertyInclusion(inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();
    private final SessionEventWireMapper mapper = Mappers.getMapper(SessionEventWireMapper.class);

    @Test
    void finalResultsIncludeOnlyBankedMarks() {
        var result = new GameEnded.PlayerScoreResult(UUID.randomUUID(), "PROPHETS", 1);
        JsonNode json = objectMapper.valueToTree(mapper.toWire(result));
        assertThat(json.path("objectiveMarks").asInt()).isOne();
        assertThat(json.has("score")).isFalse();
        assertThat(json.has("matchPoints")).isFalse();
    }

    @Test
    void survivorCarriesBankedMarks() {
        var payload = mapper.toWire(WinConditionMet.survivor(UUID.randomUUID(), UUID.randomUUID(), "WEAVERS", 2));
        JsonNode json = objectMapper.valueToTree(payload);
        assertThat(payload.objectiveMarks()).isEqualTo(2);
        assertThat(json.has("finalScore")).isFalse();
        assertThat(json.path("winType").asText()).isEqualTo("LAST_PLAYER_STANDING");
        assertThat(json.has("winConditions")).isFalse();
    }
}
