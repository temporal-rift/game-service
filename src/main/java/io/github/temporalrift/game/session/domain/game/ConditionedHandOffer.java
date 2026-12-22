package io.github.temporalrift.game.session.domain.game;

import java.util.Arrays;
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
        required = validateProfile(weights, forcedTypes, dealSize, minimum, probabilities);

        // Log completion mass for every suffix length and remaining required count.
        var inward = probabilities.entrySet().stream()
                .filter(entry -> isInward(entry.getKey()))
                .mapToDouble(Map.Entry::getValue)
                .sum();
        var outward = probabilities.entrySet().stream()
                .filter(entry -> !isInward(entry.getKey()))
                .mapToDouble(Map.Entry::getValue)
                .sum();
        completion = new double[remaining + 1][required + 1];
        Arrays.fill(completion[0], Double.NEGATIVE_INFINITY);
        completion[0][0] = 0;
        var logInward = Math.log(inward);
        var logOutward = Math.log(outward);
        for (int slots = 1; slots <= remaining; slots++) {
            for (int needed = 1; needed <= required; needed++) {
                completion[slots][needed] = logAdd(
                        logInward + completion[slots - 1][needed - 1], logOutward + completion[slots - 1][needed]);
            }
        }
    }

    /** Rejects impossible profiles without allocating a table sized by the requested deal. */
    public static void validate(CardDrawWeights weights, Set<CardType> forcedTypes, int dealSize, int minimum) {
        validateProfile(weights, forcedTypes, dealSize, minimum, weights.typeProbabilities());
    }

    private static int validateProfile(
            CardDrawWeights weights,
            Set<CardType> forcedTypes,
            int dealSize,
            int minimum,
            Map<CardType, Double> probabilities) {
        var forcedInward = (int)
                forcedTypes.stream().filter(ConditionedHandOffer::isInward).count();
        var remaining = dealSize - forcedTypes.size();
        var required = Math.max(0, minimum - forcedInward);
        if (minimum < 0
                || minimum > dealSize
                || remaining < required
                || forcedTypes.stream().anyMatch(type -> !weights.hasEnabledGrade(type))
                || (remaining > 0 && probabilities.isEmpty())
                || (required > 0 && probabilities.keySet().stream().noneMatch(ConditionedHandOffer::isInward))) {
            throw invalid();
        }
        return required;
    }

    private static double logAdd(double a, double b) {
        var max = Math.max(a, b);
        if (max == Double.NEGATIVE_INFINITY) {
            return max;
        }
        return max + Math.log1p(Math.exp(Math.min(a, b) - max));
    }

    public CardType drawType(RandomGenerator random) {
        var roll = random.nextDouble();
        CardType lastEligible = null;
        for (var entry : probabilities.entrySet()) {
            var nextRequired = Math.max(0, required - (isInward(entry.getKey()) ? 1 : 0));
            var mass = Math.exp(Math.log(entry.getValue())
                    + completion[remaining - 1][nextRequired]
                    - completion[remaining][required]);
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
