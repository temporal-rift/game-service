package io.github.temporalrift.game.scoring.infrastructure.adapter.out.config;

import jakarta.validation.Validator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import io.github.temporalrift.game.scoring.domain.port.out.ForesightRulesPort;
import io.github.temporalrift.game.scoring.domain.port.out.ParadoxRulesPort;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionRules;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionRulesValidator;
import io.github.temporalrift.game.shared.infrastructure.config.ExecutionRulesBinding;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "game.simulation.enabled", havingValue = "true")
class ScoringExecutionRulesConfiguration {

    @Bean
    @Primary
    ForesightRulesPort executionForesightRules(
            ExecutionRules active, ForesightRulesProperties deployment, Validator validator) {
        return ExecutionRulesBinding.servedFrom(
                ForesightRulesPort.class, active, foresightBinding(validator), deployment);
    }

    @Bean
    @Primary
    ParadoxRulesPort executionParadoxRules(
            ExecutionRules active, ParadoxRulesProperties deployment, Validator validator) {
        return ExecutionRulesBinding.servedFrom(ParadoxRulesPort.class, active, paradoxBinding(validator), deployment);
    }

    @Bean
    ExecutionRulesValidator paradoxExecutionRulesValidator(Validator validator) {
        return paradoxBinding(validator).validator();
    }

    @Bean
    ExecutionRulesValidator foresightExecutionRulesValidator(Validator validator) {
        return foresightBinding(validator).validator();
    }

    private static ExecutionRulesBinding<ParadoxRulesProperties> paradoxBinding(Validator validator) {
        return new ExecutionRulesBinding<>(ParadoxRulesProperties.class, "game.rules.paradox", validator);
    }

    private static ExecutionRulesBinding<ForesightRulesProperties> foresightBinding(Validator validator) {
        return new ExecutionRulesBinding<>(ForesightRulesProperties.class, "game.rules.foresight", validator);
    }
}
