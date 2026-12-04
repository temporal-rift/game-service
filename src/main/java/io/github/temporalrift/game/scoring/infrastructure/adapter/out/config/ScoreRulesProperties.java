package io.github.temporalrift.game.scoring.infrastructure.adapter.out.config;

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.ScoreRulesPort;

@ConfigurationProperties("game.rules.scoring")
@Validated
public record ScoreRulesProperties(
        @NotNull Map<ScoreReason, Integer> scoreDeltas,
        @DefaultValue("true") boolean writtenOutcomeShieldsAnnihilation,
        @DefaultValue("true") boolean exposeRequiresDeclaredEvent,
        @DefaultValue("true") boolean annihilationRequiresConsequence,
        @DefaultValue("true") boolean erasedOutcomeVoidsBets,
        // Ordered reasons per group name; a seat is credited only the first reason present per group and era.
        @DefaultValue Map<String, List<ScoreReason>> exclusiveCreditGroups,
        @DefaultValue("false") boolean mimicRequiresCopiedTransfer)
        implements ScoreRulesPort {

    private static final String GROUPS_KEY = "game.rules.scoring.exclusive-credit-groups";
    private static final Pattern GROUP_NAME = Pattern.compile("[a-z0-9]++(?:-[a-z0-9]++)*+");
    private static final int MAX_GROUP_NAME_LENGTH = 32;
    private static final int MIN_GROUP_SIZE = 2;
    private static final int MAX_GROUP_SIZE = 8;

    /** Applied when served rules predate the void payments: each payment ships off. */
    static final int DEFAULT_VOIDED_DELTA = 0;

    private static final List<ScoreReason> VOID_PAYMENTS = List.of(
            ScoreReason.DECLARED_OUTCOME_VOIDED,
            ScoreReason.SECRET_OUTCOME_VOIDED,
            ScoreReason.WRITTEN_OUTCOME_VOIDED,
            ScoreReason.CHAIN_LINK_VOIDED);

    /** Applied when served rules predate {@code SECRET_OUTCOME_MISSED}, so such a deployment still starts. */
    static final int DEFAULT_SECRET_OUTCOME_MISSED_DELTA = -1;

    /** Applied when served rules predate {@code DECLARED_OUTCOME_MISSED_WITH_RALLY}. */
    static final int DEFAULT_DECLARED_OUTCOME_MISSED_WITH_RALLY_DELTA = -2;

    /** Applied when served rules predate {@code DECLARED_OUTCOME_MISSED}. */
    static final int DEFAULT_DECLARED_OUTCOME_MISSED_DELTA = -1;

    /** Applied when served rules predate {@code PARADOX_STABILIZED}. */
    static final int DEFAULT_PARADOX_STABILIZED_DELTA = -1;

    /** Applied when served rules predate {@code PARADOX_DETONATED}. */
    static final int DEFAULT_PARADOX_DETONATED_DELTA = -1;

    /** Applied when served rules predate {@code ANNIHILATION_WASTED}: the reserve dial ships off. */
    static final int DEFAULT_ANNIHILATION_WASTED_DELTA = 0;

    /** Applied when served rules predate {@code CHAIN_LINK_MISSED}. */
    static final int DEFAULT_CHAIN_LINK_MISSED_DELTA = -1;

    public ScoreRulesProperties {
        Objects.requireNonNull(scoreDeltas, "game.rules.scoring.score-deltas must not be null");
        var normalized = new EnumMap<ScoreReason, Integer>(ScoreReason.class);
        normalized.putAll(scoreDeltas);
        if (!normalized.containsKey(ScoreReason.EXPOSE_SIGNATURE_REVEALED)
                && normalized.containsKey(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR)) {
            normalized.put(
                    ScoreReason.EXPOSE_SIGNATURE_REVEALED, normalized.get(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR));
        }
        if (!normalized.containsKey(ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR)
                && normalized.containsKey(ScoreReason.EXPOSE_SIGNATURE_REVEALED)) {
            normalized.put(
                    ScoreReason.EXPOSE_CHANGED_PLAYER_BEHAVIOR, normalized.get(ScoreReason.EXPOSE_SIGNATURE_REVEALED));
        }
        normalized.putIfAbsent(ScoreReason.SECRET_OUTCOME_MISSED, DEFAULT_SECRET_OUTCOME_MISSED_DELTA);
        normalized.putIfAbsent(
                ScoreReason.DECLARED_OUTCOME_MISSED_WITH_RALLY, DEFAULT_DECLARED_OUTCOME_MISSED_WITH_RALLY_DELTA);
        normalized.putIfAbsent(ScoreReason.DECLARED_OUTCOME_MISSED, DEFAULT_DECLARED_OUTCOME_MISSED_DELTA);
        normalized.putIfAbsent(ScoreReason.PARADOX_STABILIZED, DEFAULT_PARADOX_STABILIZED_DELTA);
        normalized.putIfAbsent(ScoreReason.PARADOX_DETONATED, DEFAULT_PARADOX_DETONATED_DELTA);
        normalized.putIfAbsent(ScoreReason.ANNIHILATION_WASTED, DEFAULT_ANNIHILATION_WASTED_DELTA);
        normalized.putIfAbsent(ScoreReason.CHAIN_LINK_MISSED, DEFAULT_CHAIN_LINK_MISSED_DELTA);
        VOID_PAYMENTS.forEach(reason -> normalized.putIfAbsent(reason, DEFAULT_VOIDED_DELTA));
        requireAllReasons(normalized);
        scoreDeltas = Map.copyOf(normalized);
        exclusiveCreditGroups = validGroups(exclusiveCreditGroups);
    }

    /** Keeps the configured group order, which decides which group a doubly listed reason is reported under. */
    private static Map<String, List<ScoreReason>> validGroups(Map<String, List<ScoreReason>> groups) {
        var valid = new LinkedHashMap<String, List<ScoreReason>>();
        var grouped = new HashSet<ScoreReason>();
        Objects.requireNonNullElse(groups, Map.<String, List<ScoreReason>>of()).forEach((name, reasons) -> {
            var key = GROUPS_KEY + "." + name;
            if (name.length() > MAX_GROUP_NAME_LENGTH
                    || !GROUP_NAME.matcher(name).matches()) {
                throw new IllegalArgumentException(key + " must be named in kebab case of 1 to 32 characters");
            }
            if (reasons == null || reasons.size() < MIN_GROUP_SIZE || reasons.size() > MAX_GROUP_SIZE) {
                throw new IllegalArgumentException(key + " must list 2 to 8 reasons");
            }
            if (reasons.stream().map(ScoreReason::faction).distinct().count() > 1) {
                throw new IllegalArgumentException(key + " must not mix factions");
            }
            for (var reason : reasons) {
                if (!grouped.add(reason)) {
                    throw new IllegalArgumentException(key + " lists " + reason + ", which another group lists");
                }
            }
            valid.put(name, List.copyOf(reasons));
        });
        return Collections.unmodifiableMap(valid);
    }

    @Override
    public List<List<ScoreReason>> creditGroups() {
        return List.copyOf(exclusiveCreditGroups.values());
    }

    private static void requireAllReasons(Map<ScoreReason, Integer> values) {
        Objects.requireNonNull(values, "game.rules.scoring.score-deltas must not be null");
        var missing = Arrays.stream(ScoreReason.values())
                .filter(reason -> !values.containsKey(reason) || values.get(reason) == null)
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException("game.rules.scoring.score-deltas is missing entries for: " + missing);
        }
    }

    @Override
    public int pointsDelta(ScoreReason reason) {
        return scoreDeltas.get(Objects.requireNonNull(reason, "reason must not be null"));
    }
}
