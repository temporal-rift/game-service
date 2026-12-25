package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import jakarta.validation.Validation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.bind.BindException;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.bind.validation.ValidationBindHandler;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.mock.env.MockPropertySource;
import org.springframework.validation.beanvalidation.SpringValidatorAdapter;

import io.github.temporalrift.game.session.domain.ending.StabilizationThresholds;
import io.github.temporalrift.game.session.domain.futureevent.ProbabilityBounds;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

class SessionRulesPropertiesTest {

    private static final ProbabilityBounds PROBABILITY = new ProbabilityBounds(0, 90);

    /** Five events per era for every player count from 2 to 8, the range these fixtures declare. */
    private static final Map<Integer, Integer> EVENTS_PER_ERA =
            IntStream.rangeClosed(2, 8).boxed().collect(Collectors.toMap(count -> count, count -> 5));

    @Test
    @DisplayName("binding events-per-era yields the count of each player count")
    void bindingEventsPerEra_yieldsCountPerPlayerCount() {
        var rules = bindValidated(minimalRules());

        assertThat(rules.eventsPerEra(3)).isEqualTo(3);
        assertThat(rules.eventsPerEra(4)).isEqualTo(4);
        assertThat(rules.eventsPerEra(5)).isEqualTo(5);
    }

    @Test
    @DisplayName("events-per-era without an entry for a supported player count is rejected")
    void eventsPerEra_missingPlayerCount_isRejected() {
        var source = new MockPropertySource();
        minimalRules().getSource().forEach((key, value) -> {
            if (!key.equals("game.rules.events-per-era.4")) {
                source.setProperty(key, value);
            }
        });

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    static SessionRulesProperties properties(Map<Integer, Integer> timers) {
        return new SessionRulesProperties(
                2,
                8,
                4,
                3,
                EVENTS_PER_ERA,
                7,
                7,
                100,
                30,
                timers,
                120,
                timers,
                Map.of(
                        CardCategory.PROBABILITY_SHIFTER, 35,
                        CardCategory.INFORMATION, 25,
                        CardCategory.DISRUPTION, 25,
                        CardCategory.PARADOX, 15),
                Map.of(CardGrade.I, 60, CardGrade.II, 30, CardGrade.III, 10),
                new SessionRulesProperties.Stabilization(3, 2, false),
                Set.of(SpecialAction.ANNIHILATE, SpecialAction.SEAL, SpecialAction.CORRUPT, SpecialAction.MIMIC),
                2,
                2,
                2,
                Set.of(),
                PROBABILITY,
                ActionMode.TWO_SLOT,
                new SessionRulesProperties.ObjectiveMarks(2));
    }

    @Test
    @DisplayName("actionRoundTimerSeconds returns the mapped value for a known player count")
    void actionRoundTimerSeconds_knownCount_returnsMappedValue() {
        // given
        var props = properties(Map.of(4, 45, 6, 90));

        // when / then
        assertThat(props.actionRoundTimerSeconds(4)).isEqualTo(45);
        assertThat(props.actionRoundTimerSeconds(6)).isEqualTo(90);
    }

    @Test
    @DisplayName("actionRoundTimerSeconds returns 180 for an unmapped player count")
    void actionRoundTimerSeconds_unknownCount_returnsDefault() {
        // given
        var props = properties(Map.of(4, 45));

        // when / then
        assertThat(props.actionRoundTimerSeconds(7)).isEqualTo(180);
    }

    @Test
    @DisplayName("binding hand-selection-timer-seconds yields one duration for every player count")
    void bindingHandSelectionTimer_yieldsSingleDuration() {
        var source = minimalRules().withProperty("game.rules.hand-selection-timer-seconds", "120");

        assertThat(bindValidated(source).handSelectionTimerSeconds()).isEqualTo(120);
    }

    @Test
    void cardsPerDeal_lessThanCardsPerHand_isRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionRulesProperties(
                        2,
                        8,
                        4,
                        3,
                        EVENTS_PER_ERA,
                        7,
                        5,
                        100,
                        30,
                        Map.of(3, 60),
                        60,
                        Map.of(3, 30),
                        Map.of(CardCategory.PARADOX, 1),
                        Map.of(CardGrade.I, 1),
                        new SessionRulesProperties.Stabilization(3, 2, false),
                        Set.of(SpecialAction.ANNIHILATE),
                        2,
                        2,
                        2,
                        Set.of(),
                        PROBABILITY,
                        ActionMode.TWO_SLOT,
                        new SessionRulesProperties.ObjectiveMarks(2)))
                .withMessage("cards-per-deal must be greater than or equal to cards-per-hand");
    }

    @Test
    void handDealForcedTypes_largerThanCardsPerDeal_isRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionRulesProperties(
                        2,
                        8,
                        4,
                        3,
                        EVENTS_PER_ERA,
                        7,
                        7,
                        100,
                        30,
                        Map.of(3, 60),
                        60,
                        Map.of(3, 30),
                        Map.of(CardCategory.PARADOX, 1),
                        Map.of(CardGrade.I, 1),
                        new SessionRulesProperties.Stabilization(3, 2, false),
                        Set.of(SpecialAction.ANNIHILATE),
                        2,
                        2,
                        2,
                        Set.of(
                                CardType.TRACE,
                                CardType.NULLIFY,
                                CardType.DECOY,
                                CardType.STALL,
                                CardType.REDIRECT,
                                CardType.INTERCEPT,
                                CardType.SCAN,
                                CardType.COLLIDE),
                        PROBABILITY,
                        ActionMode.TWO_SLOT,
                        new SessionRulesProperties.ObjectiveMarks(2)))
                .withMessage("hand-deal-forced-types must not exceed cards-per-deal");
    }

    @Test
    void declarationTimerSeconds_returnsMappedValueAndDefault() {
        assertThat(properties(Map.of(4, 45)).declarationTimerSeconds(4)).isEqualTo(45);
        assertThat(new SessionRulesProperties(
                                2,
                                8,
                                4,
                                3,
                                EVENTS_PER_ERA,
                                7,
                                7,
                                100,
                                30,
                                Map.of(3, 60),
                                60,
                                null,
                                Map.of(CardCategory.PROBABILITY_SHIFTER, 1),
                                Map.of(CardGrade.I, 1),
                                new SessionRulesProperties.Stabilization(3, 2, false),
                                Set.of(SpecialAction.ANNIHILATE),
                                2,
                                2,
                                2,
                                Set.of(),
                                PROBABILITY,
                                ActionMode.TWO_SLOT,
                                new SessionRulesProperties.ObjectiveMarks(2))
                        .declarationTimerSeconds(7))
                .isEqualTo(120);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-5"})
    @DisplayName("a non-positive hand-selection-timer-seconds fails binding")
    void nonPositiveHandSelectionTimer_failsBinding(String seconds) {
        var source = minimalRules().withProperty("game.rules.hand-selection-timer-seconds", seconds);

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @Test
    @DisplayName("a missing hand-selection-timer-seconds fails binding")
    void missingHandSelectionTimer_failsBinding() {
        var source = minimalRules();
        source.getSource().remove("game.rules.hand-selection-timer-seconds");

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @Test
    @DisplayName("binding without seal-max-uses-per-game — defaults to two uses")
    void bindingWithoutSealMaxUsesPerGame_defaultsToTwo() {
        var source = minimalRules();
        var binder = new Binder(ConfigurationPropertySources.from(source));

        var bound = binder.bind("game.rules", SessionRulesProperties.class).orElseThrow(IllegalStateException::new);

        assertThat(bound.sealMaxUsesPerGame()).isEqualTo(2);
        assertThat(bound.stabilizationThresholds()).isEqualTo(new StabilizationThresholds(3, 2, false));
    }

    @Test
    @DisplayName("binding without annihilate-earliest-round — defaults to round two")
    void bindingWithoutAnnihilateEarliestRound_defaultsToTwo() {
        assertThat(bindValidated(minimalRules()).annihilateEarliestRound()).isEqualTo(2);
    }

    @Test
    @DisplayName("binding without faction-bet-latest-round — defaults to round two")
    void bindingWithoutFactionBetLatestRound_defaultsToTwo() {
        assertThat(bindValidated(minimalRules()).factionBetLatestRound()).isEqualTo(2);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "4", "-1"})
    @DisplayName("a faction-bet-latest-round outside 1 to 3 fails binding")
    void factionBetLatestRoundOutOfRange_failsBinding(String round) {
        var source = minimalRules().withProperty("game.rules.faction-bet-latest-round", round);

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "3"})
    @DisplayName("a faction-bet-latest-round within 1 to 3 binds")
    void factionBetLatestRoundInRange_binds(String round) {
        var source = minimalRules().withProperty("game.rules.faction-bet-latest-round", round);

        assertThat(bindValidated(source).factionBetLatestRound()).isEqualTo(Integer.parseInt(round));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "4", "-1"})
    @DisplayName("an annihilate-earliest-round outside 1 to 3 fails binding")
    void annihilateEarliestRoundOutOfRange_failsBinding(String round) {
        var source = minimalRules().withProperty("game.rules.annihilate-earliest-round", round);

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @ParameterizedTest
    @ValueSource(strings = {"1", "3"})
    @DisplayName("an annihilate-earliest-round within 1 to 3 binds")
    void annihilateEarliestRoundInRange_binds(String round) {
        var source = minimalRules().withProperty("game.rules.annihilate-earliest-round", round);

        assertThat(bindValidated(source).annihilateEarliestRound()).isEqualTo(Integer.parseInt(round));
    }

    @Test
    @DisplayName("binding stabilization thresholds maps them to the domain thresholds")
    void bindingStabilizationThresholds_mapsToDomainThresholds() {
        var source = minimalRules()
                .withProperty("game.rules.stabilization.prophet-written-resolutions", "4")
                .withProperty("game.rules.stabilization.weaver-active-chain-links", "1");
        var binder = new Binder(ConfigurationPropertySources.from(source));

        var bound = binder.bind("game.rules", SessionRulesProperties.class).orElseThrow(IllegalStateException::new);

        assertThat(bound.stabilizationThresholds()).isEqualTo(new StabilizationThresholds(4, 1, false));
    }

    @Test
    @DisplayName("faction stabilization claims are off unless configured on")
    void factionClaims_offByDefault_onWhenConfigured() {
        var binder = new Binder(ConfigurationPropertySources.from(minimalRules()));
        var unset = binder.bind("game.rules", SessionRulesProperties.class).orElseThrow(IllegalStateException::new);
        var on = new Binder(ConfigurationPropertySources.from(
                        minimalRules().withProperty("game.rules.stabilization.faction-claims", "true")))
                .bind("game.rules", SessionRulesProperties.class)
                .orElseThrow(IllegalStateException::new);

        assertThat(unset.stabilizationThresholds().factionClaims()).isFalse();
        assertThat(on.stabilizationThresholds().factionClaims()).isTrue();
    }

    private static MockPropertySource minimalRules() {
        return new MockPropertySource()
                .withProperty("game.rules.min-players", "3")
                .withProperty("game.rules.max-players", "5")
                .withProperty("game.rules.max-eras", "5")
                .withProperty("game.rules.max-cascaded-paradoxes", "3")
                .withProperty("game.rules.events-per-era.3", "3")
                .withProperty("game.rules.events-per-era.4", "4")
                .withProperty("game.rules.events-per-era.5", "5")
                .withProperty("game.rules.cards-per-hand", "5")
                .withProperty("game.rules.cards-per-deal", "7")
                .withProperty("game.rules.win-score-threshold", "20")
                .withProperty("game.rules.reconnect-grace-period-seconds", "30")
                .withProperty("game.rules.action-round-timer-seconds.3", "60")
                .withProperty("game.rules.hand-selection-timer-seconds", "60")
                .withProperty("game.rules.card-category-weights.PROBABILITY_SHIFTER", "35")
                .withProperty("game.rules.card-category-weights.INFORMATION", "25")
                .withProperty("game.rules.card-category-weights.DISRUPTION", "25")
                .withProperty("game.rules.card-category-weights.PARADOX", "15")
                .withProperty("game.rules.card-grade-weights.I", "60")
                .withProperty("game.rules.card-grade-weights.II", "30")
                .withProperty("game.rules.card-grade-weights.III", "10")
                .withProperty("game.rules.once-era-budgeted-specials[0]", "SEAL")
                .withProperty("game.rules.probability.floor", "0")
                .withProperty("game.rules.probability.ceiling", "90");
    }

    @Test
    void deploymentDealSizeMustFitTheHandDealtContract() {
        var source = minimalRules();
        source.setProperty("game.rules.cards-per-deal", "9");
        assertThat(bindValidated(source).cardsPerDeal()).isEqualTo(9);

        source.setProperty("game.rules.cards-per-deal", "10");
        assertThatThrownBy(() -> bindValidated(source)).isInstanceOf(BindException.class);
    }

    @Test
    void objectiveModeBindsDefaultAndRejectsImpossibleMinimum() {
        var source = minimalRules().withProperty("game.rules.action-mode", "TWO_SLOT");
        assertThat(bindValidated(source).minimumOfferedInwardCards()).isEqualTo(2);
        source.setProperty("game.rules.objective-marks.minimum-offered-inward-cards", "3");
        assertThat(bindValidated(source).minimumOfferedInwardCards()).isEqualTo(3);
        source.setProperty("game.rules.card-category-weights.PROBABILITY_SHIFTER", "0");
        assertThatThrownBy(() -> bindValidated(source))
                .isInstanceOf(BindException.class)
                .hasRootCauseMessage("game.rules.objective-marks.minimum-offered-inward-cards: "
                        + "cannot be satisfied by the configured deal and enabled cards");
    }

    @Test
    void defaultGamesRequirePlansAndRejectAnUnsupportedOverride() {
        var source = minimalRules();
        assertThat(bindValidated(source).actionMode()).isEqualTo(ActionMode.TWO_SLOT);
        source.setProperty("game.rules.action-mode", "SINGLE_SLOT");
        assertThatThrownBy(() -> bindValidated(source))
                .isInstanceOf(BindException.class)
                .hasRootCauseMessage("game.rules.action-mode must be TWO_SLOT");
    }

    @Test
    void startupRefusesToResumeIncompatibleGames() {
        var games = mock(GameRepository.class);
        var validation = new ActiveGameValidation(games);
        validation.afterSingletonsInstantiated();
        given(games.hasIncompatibleActiveGame()).willReturn(true);
        assertThatThrownBy(validation::afterSingletonsInstantiated)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot resume games without two slots and objective mark rules");
    }

    private static SessionRulesProperties bindValidated(MockPropertySource source) {
        var validator = new SpringValidatorAdapter(
                Validation.buildDefaultValidatorFactory().getValidator());
        return new Binder(ConfigurationPropertySources.from(source))
                .bind("game.rules", Bindable.of(SessionRulesProperties.class), new ValidationBindHandler(validator))
                .orElseThrow(IllegalStateException::new);
    }

    @Test
    @DisplayName("binding the shared probability floor and ceiling exposes them as probability bounds")
    void bindingProbabilityBounds_exposesDomainBounds() {
        var source = minimalRules().withProperty("game.rules.probability.push-shift.I", "10");

        assertThat(bindValidated(source).probabilityBounds()).isEqualTo(new ProbabilityBounds(0, 90));
    }

    @Test
    @DisplayName("a missing probability ceiling fails binding")
    void missingProbabilityCeiling_failsBinding() {
        var source = minimalRules();
        source.getSource().remove("game.rules.probability.ceiling");

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @Test
    @DisplayName("a missing probability namespace fails binding")
    void missingProbability_failsBinding() {
        var source = minimalRules();
        source.getSource().remove("game.rules.probability.floor");
        source.getSource().remove("game.rules.probability.ceiling");

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @Test
    @DisplayName("a non-positive stabilization threshold fails binding")
    void nonPositiveStabilizationThreshold_failsBinding() {
        var source = minimalRules().withProperty("game.rules.stabilization.weaver-active-chain-links", "0");

        assertThatExceptionOfType(BindException.class).isThrownBy(() -> bindValidated(source));
    }

    @Test
    void nonPositiveActionTimer_isRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> properties(Map.of(3, -1)))
                .withMessage("action-round-timer-seconds must contain only positive values");
    }

    @Test
    void nonPositiveDeclarationTimer_isRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new SessionRulesProperties(
                        2,
                        8,
                        4,
                        3,
                        EVENTS_PER_ERA,
                        7,
                        7,
                        100,
                        30,
                        Map.of(3, 60),
                        60,
                        Map.of(3, 0),
                        Map.of(CardCategory.PARADOX, 1),
                        Map.of(CardGrade.I, 1),
                        new SessionRulesProperties.Stabilization(3, 2, false),
                        Set.of(SpecialAction.ANNIHILATE),
                        2,
                        2,
                        2,
                        Set.of(),
                        PROBABILITY,
                        ActionMode.TWO_SLOT,
                        new SessionRulesProperties.ObjectiveMarks(2)))
                .withMessage("declaration-timer-seconds must contain only positive values");
    }
}
