package io.github.temporalrift.game.action.infrastructure.adapter.out.config;

import java.util.HashMap;
import java.util.Map;

import jakarta.validation.Validator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import io.github.temporalrift.game.action.domain.port.out.CampaignRules;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionRules;
import io.github.temporalrift.game.shared.infrastructure.config.ExecutionRulesBinding;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "game.simulation.enabled", havingValue = "true")
class CampaignExecutionRulesConfiguration {
    @Bean
    @Primary
    CampaignRules executionCampaignRules(
            ExecutionRules active, CampaignProbabilityRules deployment, Validator validator) {
        ExecutionRules effective = () -> active.current().map(context -> {
            var properties = new HashMap<>(context.properties());
            properties.putIfAbsent("game.rules.probability.push-shift.I", Integer.toString(deployment.push()));
            return new ExecutionRules.Rules(context.digest(), properties);
        });
        return ExecutionRulesBinding.servedFrom(
                CampaignRules.class,
                effective,
                new ExecutionRulesBinding<>(Probability.class, "game.rules.probability", validator),
                deployment);
    }

    record Probability(Map<CardGrade, Integer> pushShift, int ceiling) implements CampaignRules {
        @Override
        public int push() {
            return pushShift.get(CardGrade.I);
        }
    }
}
