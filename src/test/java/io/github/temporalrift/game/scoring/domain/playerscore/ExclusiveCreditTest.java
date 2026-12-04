package io.github.temporalrift.game.scoring.domain.playerscore;

import static io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason.ANNIHILATED_OUTCOME;
import static io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason.ANNIHILATION_WASTED;
import static io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason.CORRUPTED_OPPONENT_CARD;
import static io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason.PARADOX_STABILIZED;
import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class ExclusiveCreditTest {

    static final List<List<ScoreReason>> LADDER = List.of(List.of(ANNIHILATED_OUTCOME, CORRUPTED_OPPONENT_CARD));

    @Test
    void theHighestRungPresentIsCreditedAndSuppressesTheLowerOnes() {
        var suppressions = ExclusiveCredit.suppressions(List.of(CORRUPTED_OPPONENT_CARD, ANNIHILATED_OUTCOME), LADDER);

        assertThat(suppressions).containsExactly(ANNIHILATED_OUTCOME, null);
    }

    @Test
    void aRepeatOfTheCreditedReasonIsSuppressedByItself() {
        var suppressions = ExclusiveCredit.suppressions(List.of(ANNIHILATED_OUTCOME, ANNIHILATED_OUTCOME), LADDER);

        assertThat(suppressions).containsExactly(null, ANNIHILATED_OUTCOME);
    }

    @Test
    void aLowerRungAloneIsCredited() {
        assertThat(ExclusiveCredit.suppressions(List.of(CORRUPTED_OPPONENT_CARD), LADDER))
                .containsExactly((ScoreReason) null);
    }

    @Test
    void reasonsOutsideEveryGroupAreAlwaysCredited() {
        var suppressions = ExclusiveCredit.suppressions(
                List.of(ANNIHILATION_WASTED, ANNIHILATED_OUTCOME, PARADOX_STABILIZED, ANNIHILATION_WASTED), LADDER);

        assertThat(suppressions).isEqualTo(Arrays.asList(null, null, null, null));
    }
}
