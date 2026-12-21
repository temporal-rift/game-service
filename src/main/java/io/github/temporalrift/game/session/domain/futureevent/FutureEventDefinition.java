package io.github.temporalrift.game.session.domain.futureevent;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.EventTheme;

public record FutureEventDefinition(
        UUID eventId,
        String title,
        EventTheme theme,
        List<EventTheme> successorThemes,
        List<OutcomeDefinition> outcomes) {

    public FutureEventDefinition {
        Objects.requireNonNull(eventId, "eventId must not be null");
        Objects.requireNonNull(title, "title must not be null");
        Objects.requireNonNull(theme, "theme must not be null");
        successorThemes = List.copyOf(successorThemes);
        if (successorThemes.size() != 2
                || successorThemes.getFirst() == successorThemes.getLast()
                || successorThemes.contains(theme)) {
            throw new IllegalArgumentException("Expected two distinct successor themes excluding " + theme);
        }
        Objects.requireNonNull(outcomes, "outcomes must not be null");

        if (outcomes.size() != 3) {
            throw new IllegalArgumentException("Exactly 3 outcomes must be defined");
        }
        if (outcomes.stream().map(OutcomeDefinition::outcomeId).distinct().count() != outcomes.size()) {
            throw new IllegalArgumentException("Outcome IDs must be distinct");
        }
        if (outcomes.stream().mapToInt(OutcomeDefinition::probability).sum() != 100) {
            throw new IllegalArgumentException("Sum of outcome probabilities must equal 100");
        }
        outcomes = List.copyOf(outcomes);
    }

    /**
     * Rejects a printed starting distribution that play could not start from: every outcome must be able to win and
     * sit within the probability bounds timeline enforces.
     */
    public void requireStartWithin(ProbabilityBounds bounds) {
        outcomes.stream()
                .filter(outcome -> outcome.probability() <= 0 || !bounds.contains(outcome.probability()))
                .findFirst()
                .ifPresent(outcome -> {
                    throw new IllegalArgumentException("Event " + eventId + " prints outcome " + outcome.outcomeId()
                            + " at " + outcome.probability() + "; printed weights must be positive and within ["
                            + bounds.floor() + ", " + bounds.ceiling() + "]");
                });
    }

    public record OutcomeDefinition(UUID outcomeId, String description, int probability) {

        public OutcomeDefinition {
            Objects.requireNonNull(outcomeId, "outcomeId must not be null");
            Objects.requireNonNull(description, "description must not be null");

            if (probability < 0 || probability > 100) {
                throw new IllegalArgumentException("Probability must be between 0 and 100");
            }
        }
    }
}
