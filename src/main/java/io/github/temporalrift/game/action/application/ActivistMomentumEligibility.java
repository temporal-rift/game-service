package io.github.temporalrift.game.action.application;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistEraState;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.CampaignRules;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

/** Uses the preceding banked mark for objective games and declaration success for legacy games. */
@Component
public class ActivistMomentumEligibility {

    private final ActivistEraStateRepository activistEraStateRepository;

    private final ObjectiveStateRepository states;
    private final CampaignRules rules;

    public ActivistMomentumEligibility(
            ActivistEraStateRepository activistEraStateRepository,
            ObjectiveStateRepository states,
            CampaignRules rules) {
        this.states = states;
        this.rules = rules;
        this.activistEraStateRepository = activistEraStateRepository;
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
        var objective = states.findState(gameId);
        if (objective.isPresent()) {
            var state = objective.get();
            return state.era() == eraNumber && state.ready() && state.momentum().contains(playerId);
        }
        return activistEraStateRepository
                .findByGameIdAndEraNumberAndActivistPlayerId(gameId, eraNumber - 1, playerId)
                .map(ActivistEraState::declarationSucceeded)
                .orElse(false);
    }
}
