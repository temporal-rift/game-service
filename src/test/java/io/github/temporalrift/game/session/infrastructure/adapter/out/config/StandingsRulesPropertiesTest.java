package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.session.domain.ending.StandingsCompatibility;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

class StandingsRulesPropertiesTest {

    @Test
    void acceptsANonIncreasingAwardList() {
        var rules = new StandingsRulesProperties(StandingsFormat.ERA_PLACEMENT, List.of(3, 1, 1, 0));

        assertThat(rules.awards()).containsExactly(3, 1, 1, 0);
    }

    @Test
    void rejectsAnEmptyOrTooLongList() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StandingsRulesProperties(StandingsFormat.TOTAL, List.of()))
                .withMessageContaining("game.rules.standings.awards must have 1 to 4 entries");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StandingsRulesProperties(StandingsFormat.TOTAL, List.of(4, 3, 2, 1, 0)))
                .withMessageContaining("game.rules.standings.awards must have 1 to 4 entries");
    }

    @Test
    void namesTheOffendingEntry() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StandingsRulesProperties(StandingsFormat.TOTAL, List.of(5)))
                .withMessageContaining("game.rules.standings.awards[0]");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StandingsRulesProperties(StandingsFormat.TOTAL, List.of(2, 3)))
                .withMessageContaining("game.rules.standings.awards[1]");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StandingsRulesProperties(StandingsFormat.TOTAL, List.of(2, -1)))
                .withMessageContaining("game.rules.standings.awards[1]");
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new StandingsRulesProperties(StandingsFormat.TOTAL, Arrays.asList(2, null)))
                .withMessageContaining("game.rules.standings.awards[1]");
    }

    @Test
    void eraPlacementConflictsWithNormalVictoryAndFactionClaims() {
        assertThat(StandingsCompatibility.conflict(StandingsFormat.ERA_PLACEMENT, true, false))
                .hasValueSatisfying(message -> assertThat(message)
                        .contains("game.rules.standings.format", "game.rules.victory.normal-victory"));
        assertThat(StandingsCompatibility.conflict(StandingsFormat.ERA_PLACEMENT, false, true))
                .hasValueSatisfying(message -> assertThat(message)
                        .contains("game.rules.standings.format", "game.rules.stabilization.faction-claims"));
        assertThat(StandingsCompatibility.conflict(StandingsFormat.ERA_PLACEMENT, false, false))
                .isEmpty();
        assertThat(StandingsCompatibility.conflict(StandingsFormat.TOTAL, true, true))
                .isEmpty();
    }
}
