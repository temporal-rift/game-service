package io.github.temporalrift.game.scoring.application.command;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.context.ActionScoringFact;
import io.github.temporalrift.game.scoring.domain.context.AnnihilationFact;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContext;
import io.github.temporalrift.game.scoring.domain.context.EventOutcomeFact;
import io.github.temporalrift.game.scoring.domain.event.OutcomeApplied;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.ParadoxRulesPort;
import io.github.temporalrift.game.scoring.domain.port.out.ScoreRulesPort;
import io.github.temporalrift.game.shared.domain.model.Faction;

@Component
class EraScoreEvaluator {

    private static final Set<ScoreReason> VOIDABLE_MISSES = Set.of(
            ScoreReason.DECLARED_OUTCOME_MISSED,
            ScoreReason.DECLARED_OUTCOME_MISSED_WITH_RALLY,
            ScoreReason.SECRET_OUTCOME_MISSED);

    private final ScoreRulesPort scoreRules;
    private final ParadoxRulesPort paradoxRules;

    EraScoreEvaluator(ScoreRulesPort scoreRules, ParadoxRulesPort paradoxRules) {
        this.scoreRules = Objects.requireNonNull(scoreRules, "scoreRules must not be null");
        this.paradoxRules = Objects.requireNonNull(paradoxRules, "paradoxRules must not be null");
    }

    List<PlayerScoreDecision> evaluate(EraScoringContext context, List<OutcomeApplied> outcomes) {
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(outcomes, "outcomes must not be null");

        var decisions = new ArrayList<PlayerScoreDecision>();
        boolean writingShields = scoreRules.writtenOutcomeShieldsAnnihilation();

        for (var player : context.players()) {
            switch (player.faction()) {
                case PROPHETS ->
                    decisions.addAll(prophetDecisions(player.playerId(), context, outcomes, writingShields));
                case ERASERS -> decisions.addAll(eraserDecisions(player.playerId(), context, outcomes, writingShields));
                case WEAVERS -> decisions.addAll(weaverDecisions(player.playerId(), context, outcomes));
                case ACTIVISTS, REVISIONISTS ->
                    decisions.addAll(actionDecisions(player.playerId(), player.faction(), context));
            }
        }

        // Cross-faction: score each affected event once per era for every player. Older producers could
        // publish one fact per finding on the same event; those facts share one scoring unit.
        for (var player : context.players()) {
            decisions.addAll(paradoxCascadeDecisions(player.playerId(), context));
        }
        // Each Stabilize on an event that resolved costs its player once; the context holds only such plays.
        for (var stabilize : context.stabilizeFacts()) {
            decisions.add(
                    new PlayerScoreDecision(stabilize.playerId(), ScoreReason.PARADOX_STABILIZED, context.eraNumber()));
        }

        decisions.sort(Comparator.comparing(PlayerScoreDecision::playerId)
                .thenComparing(d -> d.reason().name()));

        return decisions;
    }

    /** The final era's concealment bonus for every Revisionist whose Mimic no other player's Trace revealed. */
    List<PlayerScoreDecision> untracedRevisionistDecisions(EraScoringContext context, Set<UUID> exposedPlayerIds) {
        return context.players().stream()
                .filter(player -> player.faction() == Faction.REVISIONISTS)
                .filter(player -> !exposedPlayerIds.contains(player.playerId()))
                .map(player ->
                        new PlayerScoreDecision(player.playerId(), ScoreReason.MIMIC_NEVER_TRACED, context.eraNumber()))
                .toList();
    }

    private List<PlayerScoreDecision> paradoxCascadeDecisions(UUID playerId, EraScoringContext context) {
        var decisions = new ArrayList<PlayerScoreDecision>();
        boolean contested = paradoxRules.detonateContestsStabilize();
        // Seeded with events already penalized in an earlier era so a still-cascading event is not
        // charged again; within this era, multiple findings on the same event still collapse to one.
        var scoredEvents = new HashSet<>(context.priorCascadePenaltyEventIds());
        for (var fact : context.paradoxCascadeFacts()) {
            boolean alreadyScored = !scoredEvents.add(fact.affectedEventId());
            if (alreadyScored) {
                continue;
            }
            boolean detonated = fact.detonatedByPlayerIds().contains(playerId);
            // Contested, tearing time costs the detonator more than the table; otherwise a Detonate doubles the
            // penalty of everyone who did not detonate.
            int multiplier = contested || fact.detonatedByPlayerIds().isEmpty() || detonated ? 1 : 2;
            decisions.add(new PlayerScoreDecision(
                    playerId, ScoreReason.PARADOX_CASCADE_PENALTY, fact.eraNumber(), multiplier));
            if (contested && detonated) {
                decisions.add(new PlayerScoreDecision(playerId, ScoreReason.PARADOX_DETONATED, fact.eraNumber()));
            }
        }
        return decisions;
    }

    private List<PlayerScoreDecision> prophetDecisions(
            UUID playerId, EraScoringContext context, List<OutcomeApplied> outcomes, boolean writingShields) {
        var decisions = new ArrayList<PlayerScoreDecision>();
        boolean writingVoided = false;
        for (var outcome : outcomes) {
            var written = findEventFact(context, outcome.eventId()).filter(fact -> fact.writtenOutcomeId() != null);
            // A shielded erasure expires the writing and any Fulfillment on it, as a Stall does.
            if (writingShields
                    && written.filter(fact -> context.isWritingShielded(fact.eventId()))
                            .isPresent()) {
                writingVoided = true;
                continue;
            }
            written.ifPresent(fact -> {
                boolean resolvedAsWritten = fact.writtenOutcomeId().equals(outcome.winningOutcomeId());
                boolean declaredFulfillment = context.fulfillmentDeclarations().stream()
                        .anyMatch(declaration -> declaration.playerId().equals(playerId)
                                && declaration.targetEventId().equals(outcome.eventId()));
                var reason = prophetReason(resolvedAsWritten, declaredFulfillment);
                decisions.add(new PlayerScoreDecision(playerId, reason, context.eraNumber()));
            });
        }
        // Paid once, with or without Fulfillment, and only for an event that resolved.
        if (writingVoided) {
            voidPayment(playerId, ScoreReason.WRITTEN_OUTCOME_VOIDED, context).ifPresent(decisions::add);
        }
        return decisions;
    }

    /** A void payment, or none while its configured delta is 0 so the served default leaves no trace. */
    private Optional<PlayerScoreDecision> voidPayment(UUID playerId, ScoreReason reason, EraScoringContext context) {
        return scoreRules.pointsDelta(reason) == 0
                ? Optional.empty()
                : Optional.of(new PlayerScoreDecision(playerId, reason, context.eraNumber()));
    }

    private static ScoreReason prophetReason(boolean resolvedAsWritten, boolean declaredFulfillment) {
        if (!resolvedAsWritten) {
            return ScoreReason.EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN;
        }
        return declaredFulfillment ? ScoreReason.FULFILLMENT_SUCCEEDED : ScoreReason.EVENT_RESOLVED_AS_WRITTEN;
    }

    private List<PlayerScoreDecision> eraserDecisions(
            UUID playerId, EraScoringContext context, List<OutcomeApplied> outcomes, boolean writingShields) {
        var decisions = new ArrayList<PlayerScoreDecision>();
        boolean requiresConsequence = scoreRules.annihilationRequiresConsequence();

        context.annihilationFacts().stream()
                .filter(fact -> fact.playerId().equals(playerId))
                .filter(AnnihilationFact::creditable)
                .filter(fact -> !(writingShields && context.isShielded(fact)))
                .map(fact -> !requiresConsequence || changedItsWinner(fact, outcomes)
                        ? ScoreReason.ANNIHILATED_OUTCOME
                        // Without a consequence the erasure is a lost bet, like the other factions' misses.
                        : ScoreReason.ANNIHILATION_WASTED)
                .forEach(reason -> decisions.add(new PlayerScoreDecision(playerId, reason, context.eraNumber())));

        // tookEffect is null until a resolution-time confirmation arrives that the correlated card's
        // inversion actually applied rather than being voided by a Seal — see CorruptCorrelationFact.
        context.corruptCorrelations().stream()
                .filter(fact -> fact.corruptingPlayerId().equals(playerId))
                .filter(fact -> Boolean.TRUE.equals(fact.tookEffect()))
                .forEach(fact -> decisions.add(
                        new PlayerScoreDecision(playerId, ScoreReason.CORRUPTED_OPPONENT_CARD, context.eraNumber())));

        return decisions;
    }

    // An event with no applied outcome this era stalled or cascaded, so no erasure on it changed a winner.
    private static boolean changedItsWinner(AnnihilationFact fact, List<OutcomeApplied> outcomes) {
        return outcomes.stream()
                .filter(outcome -> outcome.eventId().equals(fact.eventId()))
                .anyMatch(outcome -> outcome.creditsErasureOf(fact.outcomeId()));
    }

    private List<PlayerScoreDecision> weaverDecisions(
            UUID playerId, EraScoringContext context, List<OutcomeApplied> outcomes) {
        var decisions = new ArrayList<PlayerScoreDecision>();
        context.chainFacts().stream()
                .filter(fact -> fact.playerId().equals(playerId))
                .map(fact -> new PlayerScoreDecision(playerId, fact.reason(), fact.eraNumber()))
                .forEach(decisions::add);
        if (linkVoided(playerId, context, outcomes)) {
            voidPayment(playerId, ScoreReason.CHAIN_LINK_VOIDED, context).ifPresent(decisions::add);
        }
        return decisions;
    }

    /**
     * Whether the Weaver's pending link cleared this era because its outcome was erased, while its event still resolved
     * and the chain did not break. A stalled or cascaded event, and a break, void nothing.
     */
    private static boolean linkVoided(UUID playerId, EraScoringContext context, List<OutcomeApplied> outcomes) {
        boolean broke = context.chainFacts().stream()
                .anyMatch(fact -> fact.playerId().equals(playerId)
                        && fact.reason() == ScoreReason.CHAIN_BROKEN
                        && fact.eraNumber() == context.eraNumber());
        return !broke
                && context.clearedLinks().stream()
                        .filter(link -> link.playerId().equals(playerId))
                        .filter(link -> outcomes.stream()
                                .anyMatch(outcome -> outcome.eventId().equals(link.eventId())))
                        .anyMatch(link -> context.annihilationFacts().stream().anyMatch(link::erasedBy));
    }

    // Decisions come only from recorded action facts, so a player with no fact in the era scores nothing.
    private List<PlayerScoreDecision> actionDecisions(UUID playerId, Faction faction, EraScoringContext context) {
        boolean erasureVoidsBets = scoreRules.erasedOutcomeVoidsBets();
        boolean mimicNeedsCopy = scoreRules.mimicRequiresCopiedTransfer();
        var playerFacts = context.actionFacts().stream()
                .filter(fact -> fact.playerId().equals(playerId))
                .toList();
        var decisions = new ArrayList<PlayerScoreDecision>();
        playerFacts.stream()
                .filter(fact -> !(erasureVoidsBets && isVoidedMiss(fact, context)))
                .filter(fact -> !(mimicNeedsCopy && isUncopiedMimic(fact, context)))
                .map(fact -> new PlayerScoreDecision(playerId, fact.reason(), context.eraNumber()))
                .forEach(decisions::add);
        // The bet still resolves void as before: the payment adds points and nothing else.
        if (erasureVoidsBets && playerFacts.stream().anyMatch(fact -> isVoidedMiss(fact, context))) {
            var payment = faction == Faction.ACTIVISTS
                    ? ScoreReason.DECLARED_OUTCOME_VOIDED
                    : ScoreReason.SECRET_OUTCOME_VOIDED;
            voidPayment(playerId, payment, context).ifPresent(decisions::add);
        }
        return decisions;
    }

    /** A Mimic credit with no copy of another player's transfer to its outcome that took effect. */
    private static boolean isUncopiedMimic(ActionScoringFact fact, EraScoringContext context) {
        return fact.reason() == ScoreReason.MIMIC_CONTRIBUTED_TO_WIN
                && !context.mimicCopyTookEffect(fact.playerId(), fact.targetEventId(), fact.targetOutcomeId());
    }

    /**
     * A miss whose bet named an outcome annihilated this era is void, as a stalled bet: nobody can be wrong about an
     * outcome that no longer exists. A win on such an outcome cannot occur, so only misses are dropped.
     */
    private static boolean isVoidedMiss(ActionScoringFact fact, EraScoringContext context) {
        return VOIDABLE_MISSES.contains(fact.reason())
                && context.annihilationFacts().stream().anyMatch(fact::betOn);
    }

    private Optional<EventOutcomeFact> findEventFact(EraScoringContext context, UUID eventId) {
        return context.eventOutcomes().stream()
                .filter(fact -> fact.eventId().equals(eventId))
                .findFirst();
    }
}
