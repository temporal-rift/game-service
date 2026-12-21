package io.github.temporalrift.game.session.infrastructure.adapter.out.kafka;

import static org.assertj.core.api.Assertions.assertThat;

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
    void onlyObjectiveGamesPublishThePinnedEdition() {
        var legacy = gameStarted(GameStarted.VictoryRules.of(StandingsFormat.TOTAL, List.of(), true, 25));
        var objective = new GameStarted(
                legacy.gameId(),
                legacy.lobbyId(),
                legacy.players(),
                1,
                30,
                legacy.victory(),
                ActionMode.TWO_SLOT,
                ObjectiveMarkRules.FIVE_ERAS);
        assertThat(objectMapper.valueToTree(mapper.toWire(legacy)).has("objectiveMarkRules"))
                .isFalse();
        var rules = mapper.toWire(objective).objectiveMarkRules();
        assertThat(rules.maxEras()).isEqualTo(5);
        assertThat(rules.maxMarksPerEra()).isOne();
    }

    @Test
    void wirePayload_underTotal_carriesTheThresholdAndOmitsTheAwards() {
        JsonNode victory = objectMapper
                .valueToTree(mapper.toWire(
                        gameStarted(GameStarted.VictoryRules.of(StandingsFormat.TOTAL, List.of(2, 1), true, 25))))
                .path("victory");

        assertThat(victory.path("standingsFormat").asText()).isEqualTo("TOTAL");
        assertThat(victory.path("normalVictory").asBoolean()).isTrue();
        assertThat(victory.path("winScoreThreshold").asInt()).isEqualTo(25);
        assertThat(victory.has("placementAwards")).isFalse();
    }

    @Test
    void wirePayload_underEraPlacement_carriesTheAwardsAndOmitsTheThreshold() {
        JsonNode victory = objectMapper
                .valueToTree(mapper.toWire(gameStarted(
                        GameStarted.VictoryRules.of(StandingsFormat.ERA_PLACEMENT, List.of(3, 1), false, 25))))
                .path("victory");

        assertThat(victory.path("standingsFormat").asText()).isEqualTo("ERA_PLACEMENT");
        assertThat(victory.path("normalVictory").asBoolean()).isFalse();
        assertThat(victory.path("placementAwards")).isEqualTo(objectMapper.readTree("[3, 1]"));
        assertThat(victory.has("winScoreThreshold")).isFalse();
    }

    @Test
    void gameEnded_omitsMatchPointsUnderTotalAndCarriesThemUnderEraPlacement() {
        var playerId = UUID.randomUUID();
        JsonNode total = objectMapper.valueToTree(mapper.toWire(new GameEnded(
                UUID.randomUUID(), "COLLAPSE", List.of(new GameEnded.PlayerScoreResult(playerId, "ERASERS", 9)))));
        JsonNode placement = objectMapper.valueToTree(mapper.toWire(new GameEnded(
                UUID.randomUUID(),
                "COLLAPSE",
                List.of(new GameEnded.PlayerScoreResult(playerId, "ERASERS", 9, new MatchPoints(7, 12))))));

        assertThat(total.path("finalScores").get(0).has("matchPoints")).isFalse();
        assertThat(placement.path("finalScores").get(0).path("matchPoints")).isEqualTo(objectMapper.readTree("""
                        {"numerator": 7, "denominator": 12}
                        """));
    }

    private static GameStarted gameStarted(GameStarted.VictoryRules victory) {
        return new GameStarted(
                UUID.randomUUID(),
                UUID.randomUUID(),
                List.of(new GameStarted.Player(UUID.randomUUID(), "Ada")),
                1,
                30,
                victory);
    }
}
