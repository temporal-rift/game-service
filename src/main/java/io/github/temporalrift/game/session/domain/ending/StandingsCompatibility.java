package io.github.temporalrift.game.session.domain.ending;

import java.util.Optional;

import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

/**
 * Era placement ranks seats by match points alone, so it cannot run beside a rule that ends or awards the game by
 * total score or faction claims.
 */
public final class StandingsCompatibility {

    public static final String FORMAT_KEY = "game.rules.standings.format";
    public static final String NORMAL_VICTORY_KEY = "game.rules.victory.normal-victory";
    public static final String FACTION_CLAIMS_KEY = "game.rules.stabilization.faction-claims";

    private StandingsCompatibility() {}

    /** @return the conflict naming both keys, or empty when the rules fit together */
    public static Optional<String> conflict(StandingsFormat format, boolean normalVictory, boolean factionClaims) {
        if (format != StandingsFormat.ERA_PLACEMENT) {
            return Optional.empty();
        }
        if (normalVictory) {
            return Optional.of(FORMAT_KEY + " ERA_PLACEMENT requires " + NORMAL_VICTORY_KEY + " false");
        }
        if (factionClaims) {
            return Optional.of(FORMAT_KEY + " ERA_PLACEMENT requires " + FACTION_CLAIMS_KEY + " false");
        }
        return Optional.empty();
    }
}
