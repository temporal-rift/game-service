package io.github.temporalrift.game.shared.domain.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.List;

import org.junit.jupiter.api.Test;

class MatchPointsTest {

    @Test
    void isHeldInLowestTerms() {
        assertThat(new MatchPoints(4, 8)).isEqualTo(new MatchPoints(1, 2));
        assertThat(new MatchPoints(0, 5)).isEqualTo(MatchPoints.ZERO);
    }

    @Test
    void addsExactly() {
        assertThat(new MatchPoints(1, 3).plus(new MatchPoints(1, 4))).isEqualTo(new MatchPoints(7, 12));
    }

    @Test
    void meanOfAwardsIsExactAndEmptyIsZero() {
        assertThat(MatchPoints.mean(List.of(2, 1, 0))).isEqualTo(MatchPoints.of(1));
        assertThat(MatchPoints.mean(List.of(1, 0))).isEqualTo(new MatchPoints(1, 2));
        assertThat(MatchPoints.mean(List.of())).isEqualTo(MatchPoints.ZERO);
    }

    @Test
    void comparesByValue() {
        assertThat(new MatchPoints(7, 12)).isGreaterThan(new MatchPoints(1, 2));
        assertThat(new MatchPoints(2, 4)).isEqualByComparingTo(new MatchPoints(1, 2));
    }

    @Test
    void rejectsNegativePointsAndNonPositiveDenominators() {
        assertThatIllegalArgumentException().isThrownBy(() -> new MatchPoints(-1, 2));
        assertThatIllegalArgumentException().isThrownBy(() -> new MatchPoints(1, 0));
    }
}
