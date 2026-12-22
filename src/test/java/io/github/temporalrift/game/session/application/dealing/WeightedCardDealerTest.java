package io.github.temporalrift.game.session.application.dealing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.port.out.StubExecutionEntropy;

@ExtendWith(MockitoExtension.class)
class WeightedCardDealerTest {

    @Mock
    SessionGameRulesPort gameRules;

    private static final UUID PLAYER_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Test
    @DisplayName("a category with the only positive weight is selected for every dealt card")
    void deal_onlyPositiveCategoryWeight_dealsThatCategory() {
        // given
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PARADOX, 1));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.I, 1));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(42));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 50, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards).isNotEmpty().allSatisfy(card -> {
            assertThat(card.cardType()).isEqualTo(CardType.COLLIDE);
            assertThat(card.grade()).isEqualTo(CardGrade.I);
        });
    }

    @Test
    @DisplayName("grade weights select only cards that support the selected grade")
    void deal_onlyGradeThreeWeight_dealsOnlyGradeThreeCapableCards() {
        // given
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.INFORMATION, 1));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.III, 1));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(7));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 50, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards).isNotEmpty().allSatisfy(card -> {
            assertThat(card.cardType()).isEqualTo(CardType.SCAN);
            assertThat(card.grade()).isEqualTo(CardGrade.III);
        });
    }

    @Test
    @DisplayName("categories without an ordinary card at an enabled grade are excluded before weighting")
    void deal_ineligibleHighWeightCategory_doesNotPreventEligibleCategoryDeal() {
        // given: Disruption has no grade-III ordinary card, while Probability Shifter does.
        given(gameRules.cardCategoryWeights())
                .willReturn(Map.of(
                        CardCategory.PROBABILITY_SHIFTER, 1,
                        CardCategory.INFORMATION, 0,
                        CardCategory.DISRUPTION, 100,
                        CardCategory.PARADOX, 0));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.III, 1));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(11));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 50, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards).isNotEmpty().allSatisfy(card -> {
            assertThat(card.cardType().getCategory()).isEqualTo(CardCategory.PROBABILITY_SHIFTER);
            assertThat(card.grade()).isEqualTo(CardGrade.III);
        });
    }

    @Test
    @DisplayName("ordinary dealing never includes reactive Paradox Resolution cards")
    void deal_defaultWeights_neverDealsReactiveCards() {
        // given
        given(gameRules.cardCategoryWeights())
                .willReturn(Map.of(
                        CardCategory.PROBABILITY_SHIFTER, 35,
                        CardCategory.INFORMATION, 25,
                        CardCategory.DISRUPTION, 25,
                        CardCategory.PARADOX, 15));
        given(gameRules.cardGradeWeights()).willReturn(Map.of(CardGrade.I, 60, CardGrade.II, 30, CardGrade.III, 10));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(99));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 1_000, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards)
                .extracting(HandDealt.CardInstance::cardType)
                .doesNotContain(CardType.STABILIZE, CardType.DETONATE);
        assertThat(cards)
                .allSatisfy(
                        card -> assertThat(card.cardType().supportedGrades()).contains(card.grade()));
    }

    @Test
    @DisplayName("configured category and grade weights drive a reproducible large sample")
    void deal_configuredWeights_followExpectedDistribution() {
        // Restrict to the fully graded probability-shifter group so the configured grade rarity is directly observable.
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PROBABILITY_SHIFTER, 1));
        given(gameRules.cardGradeWeights()).willReturn(Map.of(CardGrade.I, 60, CardGrade.II, 30, CardGrade.III, 10));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(1234));

        var cards = dealer.deal(PLAYER_ID, 1, 10_000, ActionMode.SINGLE_SLOT);
        var grades =
                cards.stream().collect(Collectors.groupingBy(HandDealt.CardInstance::grade, Collectors.counting()));

        assertThat(cards)
                .allSatisfy(
                        card -> assertThat(card.cardType().getCategory()).isEqualTo(CardCategory.PROBABILITY_SHIFTER));
        assertThat(grades.get(CardGrade.I)).isBetween(5_700L, 6_300L);
        assertThat(grades.get(CardGrade.II)).isBetween(2_700L, 3_300L);
        assertThat(grades.get(CardGrade.III)).isBetween(700L, 1_300L);
    }

    @Test
    @DisplayName("forced types are included in the deal with a still-weighted grade, on top of the normal deal")
    void deal_configuredForcedTypes_includesThemWithRemainingCardsDealtNormally() {
        // given
        given(gameRules.handDealForcedTypes()).willReturn(Set.of(CardType.TRACE, CardType.NULLIFY));
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PARADOX, 1));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.I, 1));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(42));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 7, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards).hasSize(7);
        assertThat(cards).extracting(HandDealt.CardInstance::cardType).contains(CardType.TRACE, CardType.NULLIFY);
        assertThat(cards)
                .filteredOn(card -> card.cardType() != CardType.TRACE && card.cardType() != CardType.NULLIFY)
                .allSatisfy(card -> assertThat(card.cardType()).isEqualTo(CardType.COLLIDE));
    }

    @Test
    @DisplayName("forced types take the first slots in a fixed order whatever the configured set's iteration order")
    void deal_forcedTypes_landOnStableSlots() {
        // given
        var reversed = new LinkedHashSet<>(List.of(CardType.NULLIFY, CardType.TRACE));
        given(gameRules.handDealForcedTypes()).willReturn(reversed);
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PARADOX, 1));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.I, 1));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(42));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 7, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards.stream().limit(2).map(HandDealt.CardInstance::cardType))
                .containsExactly(
                        Stream.of(CardType.NULLIFY, CardType.TRACE).sorted().toArray(CardType[]::new));
    }

    @Test
    @DisplayName("no forced types configured deals every card from the normal weighted path")
    void deal_noForcedTypesConfigured_dealsOnlyFromNormalWeightedPath() {
        // given
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PARADOX, 1));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.I, 1));
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(42));

        // when
        var cards = dealer.deal(PLAYER_ID, 1, 7, ActionMode.SINGLE_SLOT);

        // then
        assertThat(cards)
                .hasSize(7)
                .allSatisfy(card -> assertThat(card.cardType()).isEqualTo(CardType.COLLIDE));
    }

    @Test
    void objectiveDealIncludesMinimumEvenWhenInwardCategoryIsRare() {
        given(gameRules.cardCategoryWeights())
                .willReturn(Map.of(CardCategory.PROBABILITY_SHIFTER, 1, CardCategory.PARADOX, Integer.MAX_VALUE));
        given(gameRules.cardGradeWeights()).willReturn(Map.of(CardGrade.I, 1));
        given(gameRules.minimumOfferedInwardCards()).willReturn(2);
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(42));

        var cards = dealer.deal(PLAYER_ID, 1, 7, ActionMode.TWO_SLOT);

        assertThat(cards).hasSize(7).allSatisfy(card -> assertThat(card.grade()).isEqualTo(CardGrade.I));
        assertThat(cards).extracting(HandDealt.CardInstance::cardInstanceId).doesNotHaveDuplicates();
        assertThat(cards.stream()
                        .filter(card -> card.cardType() == CardType.PUSH || card.cardType() == CardType.SWING)
                        .count())
                .isGreaterThanOrEqualTo(2);
    }

    @Test
    void objectiveDealPreservesGradeWeightBoundariesAndUsesNewInstancesEachEra() {
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PROBABILITY_SHIFTER, 1));
        given(gameRules.cardGradeWeights()).willReturn(Map.of(CardGrade.I, 60, CardGrade.II, 30, CardGrade.III, 10));
        given(gameRules.minimumOfferedInwardCards()).willReturn(2);
        var random = mock(RandomGenerator.class);
        given(random.nextDouble()).willReturn(0.0);
        given(random.nextInt(100)).willReturn(0, 59, 60, 89, 90, 99, 0);
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.using(random));

        var firstOffer = dealer.deal(PLAYER_ID, 1, 7, ActionMode.TWO_SLOT);
        var nextOffer = dealer.deal(PLAYER_ID, 2, 7, ActionMode.TWO_SLOT);

        assertThat(firstOffer)
                .extracting(HandDealt.CardInstance::grade)
                .containsExactly(
                        CardGrade.I,
                        CardGrade.I,
                        CardGrade.II,
                        CardGrade.II,
                        CardGrade.III,
                        CardGrade.III,
                        CardGrade.I);
        assertThat(nextOffer)
                .hasSize(7)
                .extracting(HandDealt.CardInstance::cardInstanceId)
                .doesNotContainAnyElementsOf(firstOffer.stream()
                        .map(HandDealt.CardInstance::cardInstanceId)
                        .toList());
    }

    @Test
    void forcedInwardCardCountsTowardMinimum() {
        given(gameRules.handDealForcedTypes()).willReturn(Set.of(CardType.PUSH));
        given(gameRules.cardCategoryWeights()).willReturn(weights(CardCategory.PARADOX, 1));
        given(gameRules.cardGradeWeights()).willReturn(weights(CardGrade.I, 1));
        given(gameRules.minimumOfferedInwardCards()).willReturn(1);
        var dealer = new WeightedCardDealer(gameRules, StubExecutionEntropy.seeded(42));

        assertThat(dealer.deal(PLAYER_ID, 1, 7, ActionMode.TWO_SLOT))
                .extracting(HandDealt.CardInstance::cardType)
                .containsExactly(
                        CardType.PUSH,
                        CardType.COLLIDE,
                        CardType.COLLIDE,
                        CardType.COLLIDE,
                        CardType.COLLIDE,
                        CardType.COLLIDE,
                        CardType.COLLIDE);
    }

    private static <T extends Enum<T>> Map<T, Integer> weights(T selected, int selectedWeight) {
        var weights = new EnumMap<T, Integer>(selected.getDeclaringClass());
        for (var value : selected.getDeclaringClass().getEnumConstants()) {
            weights.put(value, value == selected ? selectedWeight : 0);
        }
        return weights;
    }
}
