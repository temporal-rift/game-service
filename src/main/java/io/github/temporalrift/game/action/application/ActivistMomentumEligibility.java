package io.github.temporalrift.game.action.application;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.port.out.CampaignRules;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

/** Momentum requires a mark in the immediately preceding era. */
@Component
public class ActivistMomentumEligibility {

    private final ObjectiveStateRepository states;
    private final CampaignRules rules;

    public ActivistMomentumEligibility(ObjectiveStateRepository states, CampaignRules rules) {
        this.states = states;
        this.rules = rules;
    }

    public record Threshold(int opening, int qualifying) {}

    public Optional<Threshold> threshold(UUID gameId, int era, UUID eventId, UUID outcomeId) {
        return states.findState(gameId).map(state -> {
            int opening = state.weight(eventId, outcomeId);
            int push = rules.push();
            int ceiling = rules.ceiling();
            if (state.era() != era || opening < 0 || opening + push > ceiling) {
                throw new InvalidActionTargetException("Invalid declaration target");
            }
            return new Threshold(opening, opening + push);
        });
    }

    public boolean isEligible(UUID gameId, int eraNumber, UUID playerId) {
        if (eraNumber == 1) {
            return false;
        }
        return states.findState(gameId)
                .filter(state -> state.era() == eraNumber && state.ready())
                .map(state -> state.momentum().contains(playerId))
                .orElse(false);
    }
}
