package io.github.temporalrift.game.session.infrastructure.adapter.out.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import io.github.temporalrift.game.session.domain.port.out.StandingsRulesPort;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/**
 * How the game ranks its seats. {@code awards} gives the match points per era place: 1 to 4 entries, the first 1 to 4
 * and each later one 0 up to the one before it.
 */
@ConfigurationProperties("game.rules.standings")
@Validated
public record StandingsRulesProperties(
        @DefaultValue("TOTAL") StandingsFormat format,
        @DefaultValue({"2", "1"}) List<Integer> awards) implements StandingsRulesPort {

    static final String AWARDS_KEY = "game.rules.standings.awards";

    public StandingsRulesProperties {
        if (format == null) {
            throw new IllegalArgumentException("game.rules.standings.format must be set");
        }
        awards = validAwards(awards);
    }

    @Override
    public List<Integer> placementAwards() {
        return awards;
    }

    private static List<Integer> validAwards(List<Integer> awards) {
        if (awards == null || awards.isEmpty() || awards.size() > 4) {
            throw new IllegalArgumentException(AWARDS_KEY + " must have 1 to 4 entries");
        }
        for (int index = 0; index < awards.size(); index++) {
            if (awards.get(index) == null) {
                throw new IllegalArgumentException(entryKey(index) + " must be a number");
            }
        }
        int first = awards.getFirst();
        if (first < 1 || first > 4) {
            throw new IllegalArgumentException(entryKey(0) + " must be 1 to 4, was " + first);
        }
        for (int index = 1; index < awards.size(); index++) {
            int award = awards.get(index);
            int previous = awards.get(index - 1);
            if (award < 0 || award > previous) {
                throw new IllegalArgumentException(entryKey(index) + " must be 0 to " + previous + ", was " + award);
            }
        }
        return List.copyOf(awards);
    }

    private static String entryKey(int index) {
        return AWARDS_KEY + "[" + index + "]";
    }
}
