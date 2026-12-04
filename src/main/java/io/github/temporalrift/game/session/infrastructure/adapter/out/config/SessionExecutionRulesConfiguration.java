package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import jakarta.validation.Validator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;

import io.github.temporalrift.game.session.domain.ending.StandingsCompatibility;
import io.github.temporalrift.game.session.domain.port.out.SessionGameRulesPort;
import io.github.temporalrift.game.session.domain.port.out.SessionVictoryRulesPort;
import io.github.temporalrift.game.session.domain.port.out.StandingsRulesPort;
import io.github.temporalrift.game.shared.domain.model.InvalidExecutionRulesException;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionRules;
import io.github.temporalrift.game.shared.domain.port.out.ExecutionRulesValidator;
import io.github.temporalrift.game.shared.infrastructure.config.ExecutionRulesBinding;

/** In an isolated simulation deployment the session rules are those of the open execution context. */
@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "game.simulation.enabled", havingValue = "true")
class SessionExecutionRulesConfiguration {

    @Bean
    @Primary
    SessionGameRulesPort executionSessionRules(
            ExecutionRules active, SessionRulesProperties deployment, Validator validator) {
        return ExecutionRulesBinding.servedFrom(SessionGameRulesPort.class, active, binding(validator), deployment);
    }

    @Bean
    ExecutionRulesValidator sessionExecutionRulesValidator(Validator validator) {
        return binding(validator).validator();
    }

    @Bean
    @Primary
    SessionVictoryRulesPort executionSessionVictoryRules(
            ExecutionRules active, SessionVictoryRulesProperties deployment, Validator validator) {
        return ExecutionRulesBinding.servedFrom(
                SessionVictoryRulesPort.class, active, victoryBinding(validator), deployment);
    }

    @Bean
    ExecutionRulesValidator sessionVictoryExecutionRulesValidator(Validator validator) {
        return victoryBinding(validator).validator();
    }

    @Bean
    @Primary
    StandingsRulesPort executionStandingsRules(
            ExecutionRules active, StandingsRulesProperties deployment, Validator validator) {
        return ExecutionRulesBinding.servedFrom(
                StandingsRulesPort.class, active, standingsBinding(validator), deployment);
    }

    /** Binds the context's standings and refuses a format that conflicts with its victory or stabilization rules. */
    @Bean
    ExecutionRulesValidator standingsExecutionRulesValidator(Validator validator) {
        var standings = standingsBinding(validator);
        var victory = victoryBinding(validator);
        var session = binding(validator);
        return properties -> {
            var bound = standings.bind(properties);
            StandingsCompatibility.conflict(
                            bound.format(),
                            victory.bind(properties).normalVictory(),
                            session.bind(properties).stabilization().factionClaims())
                    .ifPresent(conflict -> {
                        throw new InvalidExecutionRulesException(StandingsCompatibility.FORMAT_KEY, conflict);
                    });
        };
    }

    private static ExecutionRulesBinding<StandingsRulesProperties> standingsBinding(Validator validator) {
        return new ExecutionRulesBinding<>(StandingsRulesProperties.class, "game.rules.standings", validator);
    }

    private static ExecutionRulesBinding<SessionVictoryRulesProperties> victoryBinding(Validator validator) {
        return new ExecutionRulesBinding<>(SessionVictoryRulesProperties.class, "game.rules.victory", validator);
    }

    private static ExecutionRulesBinding<SessionRulesProperties> binding(Validator validator) {
        return new ExecutionRulesBinding<>(SessionRulesProperties.class, "game.rules", validator);
    }
}
