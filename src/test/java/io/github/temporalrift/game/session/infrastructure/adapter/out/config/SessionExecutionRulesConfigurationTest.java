package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.temporalrift.game.shared.domain.model.InvalidExecutionRulesException;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionRules;
import io.github.temporalrift.game.shared.infrastructure.config.ExecutionRulesFixture;
import io.github.temporalrift.game.simulation.domain.execution.EffectiveRules;

class SessionExecutionRulesConfigurationTest {

    private final Validator validator =
            Validation.buildDefaultValidatorFactory().getValidator();

    private final SessionExecutionRulesConfiguration configuration = new SessionExecutionRulesConfiguration();

    private static ExecutionRules contextWith(Map<String, Object> rules) {
        var effective = new EffectiveRules(rules);
        var open = Optional.of(new ExecutionRules.Rules(effective.digest(), effective.bindable()));
        return () -> open;
    }

    @Test
    @DisplayName("an open context's session rules are served instead of the deployment's")
    void sessionRules_contextOpen_servesTheContextValue() {
        var active = contextWith(ExecutionRulesFixture.rulesWith("game.rules.reconnect-grace-period-seconds", 18));

        var served = configuration.executionSessionRules(active, null, validator);

        assertThat(served.reconnectGracePeriodSeconds()).isEqualTo(18);
    }

    @Test
    void objectiveRulesValidateTheEffectiveDealAndNameTheMinimum() {
        var rules = new HashMap<>(ExecutionRulesFixture.rules());
        rules.put("game.rules.action-mode", "TWO_SLOT");
        rules.put("game.rules.objective-marks.minimum-offered-inward-cards", 3);
        var served = configuration.executionSessionRules(contextWith(rules), null, validator);
        assertThat(served.minimumOfferedInwardCards()).isEqualTo(3);

        rules.put("game.rules.objective-marks.minimum-offered-inward-cards", 8);
        var effective = new EffectiveRules(rules).bindable();
        var sessionValidator = configuration.sessionExecutionRulesValidator(validator);
        assertThatThrownBy(() -> sessionValidator.validate(effective))
                .isInstanceOfSatisfying(
                        InvalidExecutionRulesException.class,
                        failure -> assertThat(failure.key())
                                .isEqualTo("game.rules.objective-marks.minimum-offered-inward-cards"));
    }

    @ParameterizedTest
    @ValueSource(ints = {10, Integer.MAX_VALUE})
    void executionAdmissionRejectsOversizedOffers(int dealSize) {
        var rules = new HashMap<>(ExecutionRulesFixture.rules());
        rules.put("game.rules.cards-per-deal", 9);
        var sessionValidator = configuration.sessionExecutionRulesValidator(validator);
        sessionValidator.validate(new EffectiveRules(rules).bindable());

        rules.put("game.rules.cards-per-deal", dealSize);
        var oversized = new EffectiveRules(rules).bindable();
        assertThatThrownBy(() -> sessionValidator.validate(oversized))
                .isInstanceOfSatisfying(
                        InvalidExecutionRulesException.class,
                        failure -> assertThat(failure.key()).isEqualTo("game.rules.cards-per-deal"));
    }

    @Test
    @DisplayName("the session validator accepts complete rules and identifies a missing rule")
    void validators_checkTheRulesTheModuleUses() {
        var sessionValidator = configuration.sessionExecutionRulesValidator(validator);
        var complete = new EffectiveRules(ExecutionRulesFixture.rules()).bindable();
        var withoutHand =
                new EffectiveRules(ExecutionRulesFixture.rulesWithout("game.rules.cards-per-hand")).bindable();

        sessionValidator.validate(complete);

        assertThatThrownBy(() -> sessionValidator.validate(withoutHand))
                .isInstanceOf(InvalidExecutionRulesException.class);
    }
}
