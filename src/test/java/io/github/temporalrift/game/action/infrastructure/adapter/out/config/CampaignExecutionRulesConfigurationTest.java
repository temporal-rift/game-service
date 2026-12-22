package io.github.temporalrift.game.action.infrastructure.adapter.out.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.port.out.ExecutionRules;

class CampaignExecutionRulesConfigurationTest {
    @Test
    void servingContextCanChangeBothPushAndCeilingAfterStartup() {
        var current = new AtomicReference<Optional<ExecutionRules.Rules>>(Optional.empty());
        try (var validators = Validation.buildDefaultValidatorFactory()) {
            var rules = new CampaignExecutionRulesConfiguration()
                    .executionCampaignRules(
                            current::get, new CampaignProbabilityRules(10, 90), validators.getValidator());
            assertThat(rules.ceiling()).isEqualTo(90);
            String key = "game.rules.probability.ceiling";
            current.set(Optional.of(new ExecutionRules.Rules("first", Map.of(key, "100"))));
            assertThat(rules.ceiling()).isEqualTo(100);
            assertThat(rules.push()).isEqualTo(10);
            current.set(Optional.of(
                    new ExecutionRules.Rules("second", Map.of(key, "85", "game.rules.probability.push-shift.I", "7"))));
            assertThat(rules.push()).isEqualTo(7);
            assertThat(rules.ceiling()).isEqualTo(85);
            current.set(Optional.empty());
            assertThat(rules.push()).isEqualTo(10);
        }
    }
}
