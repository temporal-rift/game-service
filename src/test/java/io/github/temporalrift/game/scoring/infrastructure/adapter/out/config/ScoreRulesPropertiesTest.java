package io.github.temporalrift.game.scoring.infrastructure.adapter.out.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.scoring.ScoreRulesTestValues;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;

class ScoreRulesPropertiesTest {

    @Test
    void exposesConfiguredScoreDelta() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.put(ScoreReason.CHAIN_COMPLETED, 12);

        var properties = new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false);

        assertThat(properties.pointsDelta(ScoreReason.CHAIN_COMPLETED)).isEqualTo(12);
    }

    @Test
    void defaultScoreTableMatchesCurrentValues() {
        var properties = new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, Map.of(), false);

        for (var reason : ScoreReason.values()) {
            assertThat(properties.pointsDelta(reason)).isEqualTo(ScoreRulesTestValues.pointsDelta(reason));
        }
    }

    @Test
    void exposesTheWrittenOutcomeShieldRule() {
        assertThat(new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, Map.of(), false)
                        .writtenOutcomeShieldsAnnihilation())
                .isTrue();
        assertThat(new ScoreRulesProperties(completeScoreDeltas(), false, true, true, true, Map.of(), false)
                        .writtenOutcomeShieldsAnnihilation())
                .isFalse();
    }

    @Test
    void exposesTheAnnihilationConsequenceRule() {
        assertThat(new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, Map.of(), false)
                        .annihilationRequiresConsequence())
                .isTrue();
        assertThat(new ScoreRulesProperties(completeScoreDeltas(), true, true, false, true, Map.of(), false)
                        .annihilationRequiresConsequence())
                .isFalse();
    }

    @Test
    void erasedOutcomeVoidsBetsIsBound() {
        assertThat(new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, Map.of(), false)
                        .erasedOutcomeVoidsBets())
                .isTrue();
        assertThat(new ScoreRulesProperties(completeScoreDeltas(), true, true, true, false, Map.of(), false)
                        .erasedOutcomeVoidsBets())
                .isFalse();
    }

    @Test
    void servedRulesPredatingThePackageReasonsUseTheirDefaults() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.PARADOX_DETONATED);
        scoreDeltas.remove(ScoreReason.ANNIHILATION_WASTED);

        var properties = new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false);

        assertThat(properties.pointsDelta(ScoreReason.PARADOX_DETONATED)).isEqualTo(-1);
        assertThat(properties.pointsDelta(ScoreReason.ANNIHILATION_WASTED)).isZero();
    }

    @Test
    void acceptsEarlierExposeKeyDuringConfigRollout() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.EXPOSE_SIGNATURE_REVEALED);

        var properties = new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false);

        assertThat(properties.pointsDelta(ScoreReason.EXPOSE_SIGNATURE_REVEALED))
                .isEqualTo(2);
        assertThat(properties.pointsDelta(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR))
                .isEqualTo(2);
    }

    @Test
    void acceptsRevealExposeKeyWithoutTheHistoricalKey() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR);

        var properties = new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false);

        assertThat(properties.pointsDelta(ScoreReason.EXPOSE_SIGNATURE_REVEALED))
                .isEqualTo(2);
        assertThat(properties.pointsDelta(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR))
                .isEqualTo(2);
    }

    @Test
    void defaultsAMissingSecretOutcomeMissedToMinusOne() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.SECRET_OUTCOME_MISSED);

        var properties = new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false);

        assertThat(properties.pointsDelta(ScoreReason.SECRET_OUTCOME_MISSED)).isEqualTo(-1);
    }

    @Test
    void keepsAConfiguredSecretOutcomeMissedIncludingZero() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.put(ScoreReason.SECRET_OUTCOME_MISSED, 0);

        assertThat(new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false)
                        .pointsDelta(ScoreReason.SECRET_OUTCOME_MISSED))
                .isZero();
    }

    @Test
    void rejectsMissingScoreReason() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.CHAIN_COMPLETED);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false))
                .withMessageContaining("CHAIN_COMPLETED");
    }

    @Test
    void rejectsMissingExposeKeys() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR);
        scoreDeltas.remove(ScoreReason.EXPOSE_SIGNATURE_REVEALED);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false))
                .withMessageContaining("EXPOSE_SIGNATURE_REVEALED");
    }

    @Test
    void rejectsNullScoreDelta() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.put(ScoreReason.CHAIN_COMPLETED, null);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false))
                .withMessageContaining("CHAIN_COMPLETED");
    }

    @Test
    void voidPaymentsDefaultToZeroAndNoGroupsAreConfigured() {
        var scoreDeltas = completeScoreDeltas();
        scoreDeltas.remove(ScoreReason.DECLARED_OUTCOME_VOIDED);
        scoreDeltas.remove(ScoreReason.CHAIN_LINK_VOIDED);

        var properties = new ScoreRulesProperties(scoreDeltas, true, true, true, true, Map.of(), false);

        assertThat(properties.pointsDelta(ScoreReason.DECLARED_OUTCOME_VOIDED)).isZero();
        assertThat(properties.pointsDelta(ScoreReason.CHAIN_LINK_VOIDED)).isZero();
        assertThat(properties.creditGroups()).isEmpty();
        assertThat(properties.mimicRequiresCopiedTransfer()).isFalse();
    }

    @Test
    void keepsCreditGroupsInTheirListedOrder() {
        var ladder = List.of(
                ScoreReason.ANNIHILATED_OUTCOME, ScoreReason.CORRUPTED_OPPONENT_CARD, ScoreReason.ANNIHILATION_WASTED);

        var properties = new ScoreRulesProperties(
                completeScoreDeltas(), true, true, true, true, Map.of("eraser-ladder", ladder), true);

        assertThat(properties.creditGroups()).containsExactly(ladder);
        assertThat(properties.mimicRequiresCopiedTransfer()).isTrue();
    }

    @Test
    void rejectsAReasonInTwoGroupsNamingTheSecondGroup() {
        var groups = new LinkedHashMap<String, List<ScoreReason>>();
        groups.put("first", List.of(ScoreReason.ANNIHILATED_OUTCOME, ScoreReason.CORRUPTED_OPPONENT_CARD));
        groups.put("second", List.of(ScoreReason.ANNIHILATED_OUTCOME, ScoreReason.ANNIHILATION_WASTED));

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, groups, false))
                .withMessageContaining("game.rules.scoring.exclusive-credit-groups.second");
    }

    @Test
    void rejectsAGroupMixingFactions() {
        var groups = Map.of("mixed", List.of(ScoreReason.ANNIHILATED_OUTCOME, ScoreReason.CHAIN_COMPLETED));

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, groups, false))
                .withMessageContaining("game.rules.scoring.exclusive-credit-groups.mixed");
    }

    @Test
    void rejectsAGroupOfOneReason() {
        var groups = Map.of("alone", List.of(ScoreReason.ANNIHILATED_OUTCOME));

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, groups, false))
                .withMessageContaining("game.rules.scoring.exclusive-credit-groups.alone");
    }

    @Test
    void rejectsAGroupNameThatIsNotKebabCase() {
        var groups =
                Map.of("Eraser_Ladder", List.of(ScoreReason.ANNIHILATED_OUTCOME, ScoreReason.CORRUPTED_OPPONENT_CARD));

        assertThatIllegalArgumentException()
                .isThrownBy(
                        () -> new ScoreRulesProperties(completeScoreDeltas(), true, true, true, true, groups, false))
                .withMessageContaining("Eraser_Ladder");
    }

    private static EnumMap<ScoreReason, Integer> completeScoreDeltas() {
        var values = new EnumMap<ScoreReason, Integer>(ScoreReason.class);
        for (var reason : ScoreReason.values()) {
            values.put(reason, ScoreRulesTestValues.pointsDelta(reason));
        }
        return values;
    }
}
