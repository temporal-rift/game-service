package io.github.temporalrift.game.session.domain.game;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardDrawWeights;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

class ConditionedHandOfferTest {

    private static final CardDrawWeights WEIGHTS = new CardDrawWeights(
            Map.of(CardCategory.PROBABILITY_SHIFTER, 1, CardCategory.PARADOX, 1), Map.of(CardGrade.I, 1));

    @Test
    void conditionalFirstSlotHasExactSuffixWeightedMass() {
        // For two draws needing one inward card: P(success) = 7/16.
        // PUSH alone owns 1/8 of that mass, therefore its conditional probability is 2/7.
        var random = mock(RandomGenerator.class);
        given(random.nextDouble()).willReturn(2.0 / 7 - 0.00001);
        assertThat(new ConditionedHandOffer(WEIGHTS, Set.of(), 2, 1).drawType(random))
                .isEqualTo(CardType.PUSH);
        given(random.nextDouble()).willReturn(2.0 / 7 + 0.00001);
        assertThat(new ConditionedHandOffer(WEIGHTS, Set.of(), 2, 1).drawType(random))
                .isEqualTo(CardType.SUPPRESS);
    }

    @Test
    void lastRequiredSlotCannotDrawOutwardCard() {
        var offer = new ConditionedHandOffer(WEIGHTS, Set.of(), 2, 1);
        var random = mock(RandomGenerator.class);
        given(random.nextDouble()).willReturn(0.99999);
        assertThat(offer.drawType(random)).isEqualTo(CardType.COLLIDE);
        assertThat(offer.drawType(random)).isEqualTo(CardType.SWING);
    }

    @Test
    void veryRareButFeasibleOffersDoNotUnderflow() {
        var rare = new CardDrawWeights(
                Map.of(CardCategory.PROBABILITY_SHIFTER, 1, CardCategory.PARADOX, 2_147_483_646),
                Map.of(CardGrade.I, 1));
        var offer = new ConditionedHandOffer(rare, Set.of(), 34, 34);
        var random = mock(RandomGenerator.class);
        given(random.nextDouble()).willReturn(0.99999);
        for (int slot = 0; slot < 34; slot++) {
            assertThat(offer.drawType(random)).isIn(CardType.PUSH, CardType.SWING);
        }
        ConditionedHandOffer.validate(rare, Set.of(), Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    @Test
    void rejectsUnreachableMinimum() {
        var forced = Set.of(CardType.COLLIDE);
        var noForced = Set.<CardType>of();
        assertThatThrownBy(() -> new ConditionedHandOffer(WEIGHTS, forced, 2, 2))
                .hasMessageContaining(ConditionedHandOffer.MINIMUM_KEY);
        assertThatThrownBy(() -> new ConditionedHandOffer(WEIGHTS, noForced, 2, 3))
                .hasMessageContaining(ConditionedHandOffer.MINIMUM_KEY);
        var noInward = new CardDrawWeights(Map.of(CardCategory.PARADOX, 1), Map.of(CardGrade.I, 1));
        assertThatThrownBy(() -> new ConditionedHandOffer(noInward, noForced, 7, 2))
                .hasMessageContaining(ConditionedHandOffer.MINIMUM_KEY);
    }
}
