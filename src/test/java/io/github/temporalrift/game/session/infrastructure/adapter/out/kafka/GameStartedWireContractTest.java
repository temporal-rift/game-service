package io.github.temporalrift.game.session.infrastructure.adapter.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.game.shared.domain.event.GameEnded;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

class GameStartedWireContractTest {

    // Match the non-null inclusion used by the outbound event publisher.
    private final JsonMapper objectMapper = JsonMapper.builder()
            .changeDefaultPropertyInclusion(inclusion -> inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
            .build();
    private final SessionEventWireMapper mapper = Mappers.getMapper(SessionEventWireMapper.class);

    @Test
    void gameStartedPinsMarksWithoutClassicVictorySettings() {
        var started = gameStarted(ObjectiveMarkRules.FIVE_ERAS);
        JsonNode json = objectMapper.valueToTree(mapper.toWire(started));
        var rules = json.path("objectiveMarkRules");
        assertThat(rules.path("maxEras").asInt()).isEqualTo(5);
        assertThat(rules.path("maxMarksPerEra").asInt()).isOne();
        assertThat(json.has("victory")).isFalse();
    }

    @Test
    void missingEditionCannotBePublished() {
        var started = gameStarted(null);
        assertThatIllegalArgumentException().isThrownBy(() -> mapper.toWire(started));
    }

    @Test
    void gameEndedIncludesTheEntireRosterAndZeroMarks() {
        var ended = new GameEnded(
                UUID.randomUUID(),
                "STABILIZATION",
                List.of(
                        new GameEnded.PlayerScoreResult(UUID.randomUUID(), "ERASERS", 9, new MatchPoints(7, 12), 2),
                        new GameEnded.PlayerScoreResult(UUID.randomUUID(), "PROPHETS", 0, null, 0)));
        JsonNode results = objectMapper.valueToTree(mapper.toWire(ended)).path("finalScores");
        assertThat(results.size()).isEqualTo(2);
        assertThat(results.get(0).path("objectiveMarks").asInt()).isEqualTo(2);
        assertThat(results.get(1).get("objectiveMarks").asInt()).isZero();
        assertThat(results.get(0).has("score")).isFalse();
        assertThat(results.get(0).has("matchPoints")).isFalse();
    }

    private static GameStarted gameStarted(ObjectiveMarkRules rules) {
        return new GameStarted(
                UUID.randomUUID(),
                UUID.randomUUID(),
                List.of(new GameStarted.Player(UUID.randomUUID(), "Ada")),
                1,
                30,
                GameStarted.VictoryRules.of(StandingsFormat.TOTAL, List.of(), true, 25),
                ActionMode.TWO_SLOT,
                rules);
    }
}
