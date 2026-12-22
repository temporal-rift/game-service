package io.github.temporalrift.game.session.domain.game;

import java.util.Map;
import java.util.Set;
import java.util.random.RandomGenerator;

import io.github.temporalrift.game.shared.domain.model.CardDrawWeights;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.InvalidExecutionRulesException;

/** Samples the original type distribution conditioned on the minimum inward count. */
public final class ConditionedHandOffer {

    public static final String MINIMUM_KEY = "game.rules.objective-marks.minimum-offered-inward-cards";

    private final Map<CardType, Double> probabilities;
    private final double[][] completion;
    private int remaining;
    private int required;

    public ConditionedHandOffer(CardDrawWeights weights, Set<CardType> forcedTypes, int dealSize, int minimum) {
        probabilities = weights.typeProbabilities();
        remaining = dealSize - forcedTypes.size();
        var forcedInward = (int)
                forcedTypes.stream().filter(ConditionedHandOffer::isInward).count();
        required = Math.max(0, minimum - forcedInward);
        if (minimum < 0
                || minimum > dealSize
                || remaining < required
                || forcedTypes.stream().anyMatch(type -> !weights.hasEnabledGrade(type))
                || (remaining > 0 && probabilities.isEmpty())) {
            throw invalid();
        }

        // Completion mass for every suffix length and remaining required count.
        var inward = probabilities.entrySet().stream()
                .filter(entry -> isInward(entry.getKey()))
                .mapToDouble(Map.Entry::getValue)
                .sum();
        var outward = probabilities.entrySet().stream()
                .filter(entry -> !isInward(entry.getKey()))
                .mapToDouble(Map.Entry::getValue)
                .sum();
        completion = new double[remaining + 1][required + 1];
        completion[0][0] = 1;
        for (int slots = 1; slots <= remaining; slots++) {
            completion[slots][0] = 1;
            for (int needed = 1; needed <= required; needed++) {
                completion[slots][needed] =
                        inward * completion[slots - 1][needed - 1] + outward * completion[slots - 1][needed];
            }
        }
        if (completion[remaining][required] <= 0) {
            throw invalid();
        }
    }

    public CardType drawType(RandomGenerator random) {
        var roll = random.nextDouble() * completion[remaining][required];
        CardType lastEligible = null;
        for (var entry : probabilities.entrySet()) {
            var nextRequired = Math.max(0, required - (isInward(entry.getKey()) ? 1 : 0));
            var mass = entry.getValue() * completion[remaining - 1][nextRequired];
            if (mass > 0) {
                lastEligible = entry.getKey();
                roll -= mass;
                if (roll < 0) {
                    return accept(lastEligible);
                }
            }
        }
        return accept(lastEligible);
    }

    private CardType accept(CardType type) {
        remaining--;
        if (isInward(type)) {
            required = Math.max(0, required - 1);
        }
        return type;
    }

    private static boolean isInward(CardType type) {
        return type == CardType.PUSH || type == CardType.SWING;
    }

    private static InvalidExecutionRulesException invalid() {
        return new InvalidExecutionRulesException(
                MINIMUM_KEY, "cannot be satisfied by the configured deal and enabled cards");
    }
}
