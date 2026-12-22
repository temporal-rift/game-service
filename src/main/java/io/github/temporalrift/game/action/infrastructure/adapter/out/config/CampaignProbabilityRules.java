package io.github.temporalrift.game.action.infrastructure.adapter.out.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.action.domain.port.out.CampaignRules;

@Component
record CampaignProbabilityRules(
        @Value("${game.rules.probability.push-shift.I:10}") int push,
        @Value("${game.rules.probability.ceiling}") int ceiling)
        implements CampaignRules {
    CampaignProbabilityRules {
        if (push < 1 || ceiling > 100 || push > ceiling) {
            throw new IllegalArgumentException("Invalid campaign probability rules");
        }
    }
}
