package io.github.temporalrift.game.scoring.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.github.temporalrift.game.scoring.ScoreRulesTestValues;
import io.github.temporalrift.game.scoring.domain.context.ActionScoringFact;
import io.github.temporalrift.game.scoring.domain.context.AnnihilationFact;
import io.github.temporalrift.game.scoring.domain.context.ChainScoringFact;
import io.github.temporalrift.game.scoring.domain.context.CorruptCorrelationFact;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContext;
import io.github.temporalrift.game.scoring.domain.context.EventOutcomeFact;
import io.github.temporalrift.game.scoring.domain.context.FulfillmentDeclarationFact;
import io.github.temporalrift.game.scoring.domain.context.MimicCopyFact;
import io.github.temporalrift.game.scoring.domain.context.ParadoxCascadeScoringFact;
import io.github.temporalrift.game.scoring.domain.context.PlayerFaction;
import io.github.temporalrift.game.scoring.domain.context.StabilizeFact;
import io.github.temporalrift.game.scoring.domain.event.OutcomeApplied;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.ParadoxRulesPort;
import io.github.temporalrift.game.shared.domain.model.Faction;

@DisplayName("EraScoreEvaluator")
class EraScoreEvaluatorTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final int ERA = 1;

    /** Detonate does not contest Stabilize here, so the cascade tests below keep the doubled-penalty rule. */
    static final ParadoxRulesPort UNCONTESTED = ScoreRulesTestValues.paradoxRules(false);

    final EraScoreEvaluator evaluator = new EraScoreEvaluator(ScoreRulesTestValues.rules(), UNCONTESTED);

    @Test
    @DisplayName("prophet receives EVENT_RESOLVED_AS_WRITTEN when written outcome wins")
    void prophetWrittenOutcomeWins() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, writtenOutcomeId, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, writtenOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).playerId()).isEqualTo(prophetId);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.EVENT_RESOLVED_AS_WRITTEN);
        assertThat(decisions.get(0).eraNumber()).isEqualTo(ERA);
    }

    @Test
    @DisplayName("prophet receives EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN when winning outcome differs")
    void prophetWrittenOutcomeLoses() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();
        var otherOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, otherOutcomeId, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, otherOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN);
    }

    @Test
    @DisplayName("prophet skips events with no written outcome")
    void prophetSkipsEventsWithNoWrittenOutcome() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var winningOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, winningOutcomeId, null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, winningOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).isEmpty();
    }

    @ParameterizedTest(name = "erased={0}, wasLeading={1}")
    @CsvSource({"true, false", "false, true", "false, false"})
    @DisplayName("eraser receives nothing for an Annihilate that did not erase a leading outcome")
    void eraserUncreditableAnnihilationScoresNothing(boolean erased, boolean wasLeading) {
        var eraserId = UUID.randomUUID();
        var eventId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(eventId, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(new AnnihilationFact(eventId, UUID.randomUUID(), eraserId, 2, erased, wasLeading)),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("eraser receives no decision without an Annihilate")
    void eraserWithoutAnnihilationScoresNothing() {
        var eraserId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(UUID.randomUUID(), UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("weaver receives CHAIN_COMPLETED from chain facts")
    void weaverChainCompleted() {
        var weaverId = UUID.randomUUID();
        var chainId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(weaverId, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(new ChainScoringFact(weaverId, chainId, ScoreReason.CHAIN_COMPLETED, ERA)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.CHAIN_COMPLETED);
    }

    @Test
    @DisplayName("weaver receives CHAIN_BROKEN from chain facts")
    void weaverChainBroken() {
        var weaverId = UUID.randomUUID();
        var chainId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(weaverId, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(new ChainScoringFact(weaverId, chainId, ScoreReason.CHAIN_BROKEN, ERA)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.CHAIN_BROKEN);
    }

    @Test
    @DisplayName("weaver chain-fact decision is stamped with the fact's own era, not the scoring pass's era")
    void weaverChainDecisionUsesFactsOwnEra() {
        var weaverId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var scoringPassEra = 3;
        var factOwnEra = 2;

        var context = new EraScoringContext(
                GAME_ID,
                scoringPassEra,
                List.of(new PlayerFaction(weaverId, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(new ChainScoringFact(weaverId, chainId, ScoreReason.CHAIN_COMPLETED, factOwnEra)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).eraNumber()).isEqualTo(factOwnEra);
    }

    @Test
    @DisplayName("activist receives scoring reason from action facts")
    void activistActionFact() {
        var activistId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(activistId, Faction.ACTIVISTS)),
                List.of(),
                List.of(new ActionScoringFact(activistId, Faction.ACTIVISTS, ScoreReason.DECLARED_OUTCOME_WON)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.DECLARED_OUTCOME_WON);
        assertThat(decisions.get(0).eraNumber()).isEqualTo(ERA);
    }

    @Nested
    @DisplayName("a bet on an annihilated outcome")
    class ErasedOutcomeBets {

        final UUID eventId = UUID.randomUUID();
        final UUID outcomeId = UUID.randomUUID();
        final UUID eraserId = UUID.randomUUID();
        final UUID bettorId = UUID.randomUUID();

        @ParameterizedTest
        @CsvSource({
            "ACTIVISTS, DECLARED_OUTCOME_MISSED_WITH_RALLY",
            "ACTIVISTS, DECLARED_OUTCOME_MISSED",
            "REVISIONISTS, SECRET_OUTCOME_MISSED"
        })
        @DisplayName("records no miss while the void rule is on")
        void missOnErasedOutcomeIsVoid(Faction faction, ScoreReason miss) {
            var context = contextWith(faction, miss, outcomeId);

            var decisions = new EraScoreEvaluator(
                            ScoreRulesTestValues.rulesWithErasedOutcomeVoidingBets(true), UNCONTESTED)
                    .evaluate(context, List.of());

            assertThat(decisions).noneMatch(decision -> decision.playerId().equals(bettorId));
        }

        @ParameterizedTest
        @CsvSource({
            "ACTIVISTS, DECLARED_OUTCOME_MISSED, DECLARED_OUTCOME_VOIDED",
            "REVISIONISTS, SECRET_OUTCOME_MISSED, SECRET_OUTCOME_VOIDED"
        })
        @DisplayName("pays the void once its configured delta is not 0")
        void voidedMissIsPaidWhenConfigured(Faction faction, ScoreReason miss, ScoreReason payment) {
            var context = contextWith(faction, miss, outcomeId);
            var rules = ScoreRulesTestValues.rules(Map.of(payment, 1), List.of(), false);

            var decisions = new EraScoreEvaluator(rules, UNCONTESTED).evaluate(context, List.of());

            assertThat(decisions)
                    .filteredOn(decision -> decision.playerId().equals(bettorId))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(payment);
        }

        @Test
        @DisplayName("records the miss when another outcome of the event was annihilated")
        void missOnSurvivingOutcomeScores() {
            var context = contextWith(Faction.ACTIVISTS, ScoreReason.DECLARED_OUTCOME_MISSED, UUID.randomUUID());

            var decisions = new EraScoreEvaluator(
                            ScoreRulesTestValues.rulesWithErasedOutcomeVoidingBets(true), UNCONTESTED)
                    .evaluate(context, List.of());

            assertThat(decisions)
                    .filteredOn(decision -> decision.playerId().equals(bettorId))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.DECLARED_OUTCOME_MISSED);
        }

        @Test
        @DisplayName("records the miss when the Annihilate on the bet's own outcome erased nothing")
        void missOnUnerasedTargetScores() {
            var context = new EraScoringContext(
                    GAME_ID,
                    ERA,
                    List.of(
                            new PlayerFaction(bettorId, Faction.ACTIVISTS),
                            new PlayerFaction(eraserId, Faction.ERASERS)),
                    List.of(),
                    List.of(new ActionScoringFact(
                            bettorId, Faction.ACTIVISTS, ScoreReason.DECLARED_OUTCOME_MISSED, eventId, outcomeId)),
                    List.of(),
                    List.of(new AnnihilationFact(eventId, outcomeId, eraserId, 2, false, false)),
                    List.of(),
                    List.of(),
                    List.of(),
                    Set.of());

            var decisions = new EraScoreEvaluator(
                            ScoreRulesTestValues.rulesWithErasedOutcomeVoidingBets(true), UNCONTESTED)
                    .evaluate(context, List.of());

            assertThat(decisions)
                    .filteredOn(decision -> decision.playerId().equals(bettorId))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.DECLARED_OUTCOME_MISSED);
        }

        @Test
        @DisplayName("records the miss while the void rule is off")
        void missScoresWhenRuleOff() {
            var context = contextWith(Faction.REVISIONISTS, ScoreReason.SECRET_OUTCOME_MISSED, outcomeId);

            var decisions = new EraScoreEvaluator(
                            ScoreRulesTestValues.rulesWithErasedOutcomeVoidingBets(false), UNCONTESTED)
                    .evaluate(context, List.of());

            assertThat(decisions)
                    .filteredOn(decision -> decision.playerId().equals(bettorId))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.SECRET_OUTCOME_MISSED);
        }

        private EraScoringContext contextWith(Faction faction, ScoreReason reason, UUID betOutcomeId) {
            return new EraScoringContext(
                    GAME_ID,
                    ERA,
                    List.of(new PlayerFaction(bettorId, faction), new PlayerFaction(eraserId, Faction.ERASERS)),
                    List.of(),
                    List.of(new ActionScoringFact(bettorId, faction, reason, eventId, betOutcomeId)),
                    List.of(),
                    List.of(new AnnihilationFact(eventId, outcomeId, eraserId, 2, true, false)),
                    List.of(),
                    List.of(),
                    List.of(),
                    Set.of());
        }
    }

    @Nested
    @DisplayName("a Mimic credit under the copied-transfer rule")
    class MimicCopiedTransfer {

        final UUID revisionistId = UUID.randomUUID();
        final UUID eventId = UUID.randomUUID();
        final UUID outcomeId = UUID.randomUUID();

        @ParameterizedTest
        @CsvSource({"true, true, true", "true, false, false", "false, false, false", "false, true, false"})
        @DisplayName("scores only when the Mimic copied another player's transfer that took effect")
        void scoresOnlyAnEffectiveCopy(boolean copied, boolean tookEffect, boolean credited) {
            var decisions = new EraScoreEvaluator(ScoreRulesTestValues.rules(Map.of(), List.of(), true), UNCONTESTED)
                    .evaluate(
                            context(List.of(MimicCopyFact.fromResolution(
                                    revisionistId, eventId, outcomeId, copied, tookEffect))),
                            List.of());

            assertThat(decisions)
                    .filteredOn(decision -> decision.reason() == ScoreReason.MIMIC_CONTRIBUTED_TO_WIN)
                    .hasSize(credited ? 1 : 0);
        }

        @Test
        @DisplayName("scores without a copy while the rule is off")
        void scoresWithoutACopyWhenRuleOff() {
            var decisions = new EraScoreEvaluator(ScoreRulesTestValues.rules(Map.of(), List.of(), false), UNCONTESTED)
                    .evaluate(context(List.of()), List.of());

            assertThat(decisions)
                    .extracting(PlayerScoreDecision::reason)
                    .contains(ScoreReason.MIMIC_CONTRIBUTED_TO_WIN);
        }

        private EraScoringContext context(List<MimicCopyFact> copies) {
            return new EraScoringContext(
                    GAME_ID,
                    ERA,
                    List.of(new PlayerFaction(revisionistId, Faction.REVISIONISTS)),
                    List.of(),
                    List.of(new ActionScoringFact(
                            revisionistId,
                            Faction.REVISIONISTS,
                            ScoreReason.MIMIC_CONTRIBUTED_TO_WIN,
                            eventId,
                            outcomeId)),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    Set.of(),
                    List.of(),
                    copies,
                    List.of());
        }
    }

    @Test
    @DisplayName("revisionist receives scoring reason from a declared preference fact")
    void revisionistDeclaredPreferenceFact() {
        var revisionistId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(revisionistId, Faction.REVISIONISTS)),
                List.of(),
                List.of(new ActionScoringFact(revisionistId, Faction.REVISIONISTS, ScoreReason.SECRET_OUTCOME_WON)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).playerId()).isEqualTo(revisionistId);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.SECRET_OUTCOME_WON);
        assertThat(decisions.get(0).eraNumber()).isEqualTo(ERA);
    }

    @Test
    @DisplayName("revisionist with no declared preference fact receives no decision")
    void revisionistWithNoDeclarationReceivesNoDecision() {
        var revisionistId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(revisionistId, Faction.REVISIONISTS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("decisions are sorted by player id then reason name")
    void decisionsAreSorted() {
        var id1 = UUID.fromString("00000000-0000-0000-0000-000000000001");
        var id2 = UUID.fromString("00000000-0000-0000-0000-000000000002");
        var chainId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(id2, Faction.WEAVERS), new PlayerFaction(id1, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(
                        new ChainScoringFact(id2, chainId, ScoreReason.CHAIN_COMPLETED, ERA),
                        new ChainScoringFact(id1, chainId, ScoreReason.CHAIN_LINK_ADDED, ERA)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(2);
        assertThat(decisions.get(0).playerId()).isEqualTo(id1);
        assertThat(decisions.get(1).playerId()).isEqualTo(id2);
    }

    @Test
    @DisplayName("prophet receives FULFILLMENT_SUCCEEDED instead of EVENT_RESOLVED_AS_WRITTEN when declared and event "
            + "resolves as written")
    void prophetFulfillmentDeclaredAndSucceeds() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, writtenOutcomeId, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(prophetId, eventId)),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, writtenOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).playerId()).isEqualTo(prophetId);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.FULFILLMENT_SUCCEEDED);
    }

    @Test
    @DisplayName("prophet receives EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN, not a Fulfillment bonus, when declared "
            + "and event resolves differently")
    void prophetFulfillmentDeclaredAndFails() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();
        var otherOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, otherOutcomeId, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(prophetId, eventId)),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, otherOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN);
    }

    @Test
    @DisplayName("prophet Fulfillment declared on an event with no written outcome produces no credit")
    void prophetFulfillmentDeclaredOnUnwrittenEvent() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var winningOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, winningOutcomeId, null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(prophetId, eventId)),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, winningOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("prophet Fulfillment declared on a cascaded event (no OutcomeApplied) produces no credit")
    void prophetFulfillmentDeclaredOnCascadedEvent() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, null, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(prophetId, eventId)),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    void prophetWritingAndFulfillmentExpireAfterRepeatedStall() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var firstWrittenOutcome = UUID.randomUUID();
        var laterWrittenOutcome = UUID.randomUUID();
        var players = List.of(new PlayerFaction(prophetId, Faction.PROPHETS));
        var firstEra = new EraScoringContext(
                GAME_ID,
                2,
                players,
                List.of(new EventOutcomeFact(eventId, null, firstWrittenOutcome, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(prophetId, eventId)),
                List.of(),
                List.of(),
                Set.of());
        var secondEra = new EraScoringContext(
                GAME_ID,
                3,
                players,
                List.of(new EventOutcomeFact(eventId, null, laterWrittenOutcome, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());
        var resolvingEra = new EraScoringContext(
                GAME_ID,
                4,
                players,
                List.of(new EventOutcomeFact(eventId, laterWrittenOutcome, laterWrittenOutcome, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        assertThat(evaluator.evaluate(firstEra, List.of())).isEmpty();
        assertThat(evaluator.evaluate(secondEra, List.of())).isEmpty();
        assertThat(evaluator.evaluate(
                        resolvingEra,
                        List.of(new OutcomeApplied(GAME_ID, 4, eventId, laterWrittenOutcome, List.of(), List.of()))))
                .singleElement()
                .satisfies(decision -> {
                    assertThat(decision.reason()).isEqualTo(ScoreReason.EVENT_RESOLVED_AS_WRITTEN);
                    assertThat(decision.eraNumber()).isEqualTo(4);
                });
    }

    @Test
    void prophetFinalEraWithoutOutcomeAwardsNoScore() {
        var prophetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var finalEra = new EraScoringContext(
                GAME_ID,
                5,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, null, UUID.randomUUID(), 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(prophetId, eventId)),
                List.of(),
                List.of(),
                Set.of());

        assertThat(evaluator.evaluate(finalEra, List.of())).isEmpty();
    }

    @Test
    @DisplayName(
            "prophet receives two separate FULFILLMENT_SUCCEEDED credits for declarations on two different " + "events")
    void prophetFulfillmentDeclaredOnTwoEvents() {
        var prophetId = UUID.randomUUID();
        var eventId1 = UUID.randomUUID();
        var eventId2 = UUID.randomUUID();
        var outcomeId1 = UUID.randomUUID();
        var outcomeId2 = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS)),
                List.of(
                        new EventOutcomeFact(eventId1, outcomeId1, outcomeId1, 1),
                        new EventOutcomeFact(eventId2, outcomeId2, outcomeId2, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new FulfillmentDeclarationFact(prophetId, eventId1),
                        new FulfillmentDeclarationFact(prophetId, eventId2)),
                List.of(),
                List.of(),
                Set.of());

        var outcomes = List.of(
                new OutcomeApplied(GAME_ID, ERA, eventId1, outcomeId1, List.of(), List.of()),
                new OutcomeApplied(GAME_ID, ERA, eventId2, outcomeId2, List.of(), List.of()));

        var decisions = evaluator.evaluate(context, outcomes);

        assertThat(decisions).hasSize(2).allMatch(d -> d.reason() == ScoreReason.FULFILLMENT_SUCCEEDED);
    }

    @Test
    @DisplayName("two different Prophets each declaring Fulfillment on the same event each receive their own credit")
    void twoProphetsDeclareFulfillmentOnSameEvent() {
        var prophetId1 = UUID.randomUUID();
        var prophetId2 = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(
                        new PlayerFaction(prophetId1, Faction.PROPHETS),
                        new PlayerFaction(prophetId2, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, writtenOutcomeId, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new FulfillmentDeclarationFact(prophetId1, eventId),
                        new FulfillmentDeclarationFact(prophetId2, eventId)),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, writtenOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions)
                .hasSize(2)
                .allMatch(d -> d.reason() == ScoreReason.FULFILLMENT_SUCCEEDED)
                .extracting("playerId")
                .containsExactlyInAnyOrder(prophetId1, prophetId2);
    }

    @Test
    @DisplayName("Fulfillment declared on an event written by a different Prophet still resolves normally")
    void prophetFulfillmentDeclaredOnEventWrittenByAnotherProphet() {
        var declaringProphetId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var writtenOutcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(declaringProphetId, Faction.PROPHETS)),
                List.of(new EventOutcomeFact(eventId, writtenOutcomeId, writtenOutcomeId, 1)),
                List.of(),
                List.of(),
                List.of(),
                List.of(new FulfillmentDeclarationFact(declaringProphetId, eventId)),
                List.of(),
                List.of(),
                Set.of());

        var outcome = new OutcomeApplied(GAME_ID, ERA, eventId, writtenOutcomeId, List.of(), List.of());

        var decisions = evaluator.evaluate(context, List.of(outcome));

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.FULFILLMENT_SUCCEEDED);
    }

    @Test
    @DisplayName("eraser receives ANNIHILATED_OUTCOME for an Annihilate that erased a leading outcome")
    void eraserReceivesAnnihilatedOutcome() {
        var eraserId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(eventId, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(new AnnihilationFact(eventId, outcomeId, eraserId, 2, true, true)),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of(outcomeListing(eventId, outcomeId)));

        assertThat(decisions).singleElement().satisfies(d -> {
            assertThat(d.reason()).isEqualTo(ScoreReason.ANNIHILATED_OUTCOME);
            assertThat(d.eraNumber()).isEqualTo(ERA);
        });
    }

    @Test
    @DisplayName("eraser receives two separate ANNIHILATED_OUTCOME credits for annihilations on two different events")
    void eraserReceivesTwoAnnihilatedOutcomeCredits() {
        var eraserId = UUID.randomUUID();
        var eventId1 = UUID.randomUUID();
        var eventId2 = UUID.randomUUID();
        var erased1 = UUID.randomUUID();
        var erased2 = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(
                        new EventOutcomeFact(eventId1, UUID.randomUUID(), null, null),
                        new EventOutcomeFact(eventId2, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(
                        new AnnihilationFact(eventId1, erased1, eraserId, 2, true, true),
                        new AnnihilationFact(eventId2, erased2, eraserId, 2, true, true)),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(
                context, List.of(outcomeListing(eventId1, erased1), outcomeListing(eventId2, erased2)));

        assertThat(decisions.stream()
                        .filter(d -> d.reason() == ScoreReason.ANNIHILATED_OUTCOME)
                        .count())
                .isEqualTo(2);
    }

    @Test
    @DisplayName("two different Erasers each annihilating receive their own ANNIHILATED_OUTCOME credit")
    void twoErasersEachAnnihilate() {
        var eraserId1 = UUID.randomUUID();
        var eraserId2 = UUID.randomUUID();
        var eventId1 = UUID.randomUUID();
        var eventId2 = UUID.randomUUID();
        var erased1 = UUID.randomUUID();
        var erased2 = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(eraserId1, Faction.ERASERS), new PlayerFaction(eraserId2, Faction.ERASERS)),
                List.of(
                        new EventOutcomeFact(eventId1, UUID.randomUUID(), null, null),
                        new EventOutcomeFact(eventId2, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(
                        new AnnihilationFact(eventId1, erased1, eraserId1, 2, true, true),
                        new AnnihilationFact(eventId2, erased2, eraserId2, 2, true, true)),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(
                context, List.of(outcomeListing(eventId1, erased1), outcomeListing(eventId2, erased2)));

        assertThat(decisions.stream()
                        .filter(d -> d.reason() == ScoreReason.ANNIHILATED_OUTCOME)
                        .map(PlayerScoreDecision::playerId))
                .containsExactlyInAnyOrder(eraserId1, eraserId2);
    }

    @Test
    @DisplayName("eraser receives CORRUPTED_OPPONENT_CARD when a correlated Corrupt is confirmed to have taken effect")
    void eraserReceivesCorruptedOpponentCardWhenConfirmed() {
        var corruptingPlayerId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(corruptingPlayerId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(eventId, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new CorruptCorrelationFact(
                        corruptingPlayerId, targetPlayerId, UUID.randomUUID(), eventId, null, outcomeId, true)),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).playerId()).isEqualTo(corruptingPlayerId);
        assertThat(decisions.get(0).reason()).isEqualTo(ScoreReason.CORRUPTED_OPPONENT_CARD);
    }

    @Test
    @DisplayName("eraser receives no credit when a correlated Corrupt is confirmed to have been voided")
    void eraserReceivesNoCreditWhenCorruptVoided() {
        var corruptingPlayerId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(corruptingPlayerId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(eventId, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new CorruptCorrelationFact(
                        corruptingPlayerId, targetPlayerId, UUID.randomUUID(), eventId, null, outcomeId, false)),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("eraser receives no credit while a correlated Corrupt's inversion outcome is still unconfirmed")
    void eraserReceivesNoCreditWhenCorruptUnconfirmed() {
        var corruptingPlayerId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(corruptingPlayerId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(eventId, UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new CorruptCorrelationFact(
                        corruptingPlayerId, targetPlayerId, UUID.randomUUID(), eventId, null, outcomeId, null)),
                List.of(),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("each chargeable Stabilize costs its player once, whatever the faction")
    void stabilizeCostsItsPlayer() {
        var activistId = UUID.randomUUID();
        var eraserId = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(activistId, Faction.ACTIVISTS), new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of(),
                List.of(new StabilizeFact(activistId, UUID.randomUUID())));

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).singleElement().satisfies(decision -> {
            assertThat(decision.playerId()).isEqualTo(activistId);
            assertThat(decision.reason()).isEqualTo(ScoreReason.PARADOX_STABILIZED);
            assertThat(decision.eraNumber()).isEqualTo(ERA);
        });
    }

    @Test
    @DisplayName("a plain cascade with no DETONATE scores every player once regardless of faction")
    void plainCascadeScoresEveryPlayerOnce() {
        var prophetId = UUID.randomUUID();
        var eraserId = UUID.randomUUID();
        var paradoxId = UUID.randomUUID();
        var affectedEventId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(prophetId, Faction.PROPHETS), new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ParadoxCascadeScoringFact(paradoxId, affectedEventId, List.of(), ERA)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions)
                .hasSize(2)
                .allMatch(d -> d.reason() == ScoreReason.PARADOX_CASCADE_PENALTY)
                .allMatch(d -> d.multiplier() == 1)
                .extracting("playerId")
                .containsExactlyInAnyOrder(prophetId, eraserId);
    }

    @Test
    @DisplayName("two findings on one event score once, while a later cascade of that event scores again")
    void multipleFindingsOnOneEventScoreOncePerEra() {
        var playerId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                2,
                List.of(new PlayerFaction(playerId, Faction.PROPHETS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), eventId, List.of(), 1),
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), eventId, List.of(), 1),
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), eventId, List.of(), 2)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).singleElement().satisfies(decision -> {
            assertThat(decision.reason()).isEqualTo(ScoreReason.PARADOX_CASCADE_PENALTY);
            assertThat(decision.eraNumber()).isEqualTo(1);
        });
    }

    @Test
    @DisplayName("an event already penalized in an earlier, separately-scored era is not penalized again")
    void reCascadingEventNotPenalizedAcrossSeparateEraScoringPasses() {
        var playerId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                2,
                List.of(new PlayerFaction(playerId, Faction.PROPHETS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ParadoxCascadeScoringFact(UUID.randomUUID(), eventId, List.of(), 2)),
                Set.of(eventId));

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).isEmpty();
    }

    @Test
    @DisplayName("two findings on one detonated event charge each player only once")
    void multipleFindingsOnDetonatedEventApplyOnePenalty() {
        var detonatorId = UUID.randomUUID();
        var otherId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(detonatorId, Faction.PROPHETS), new PlayerFaction(otherId, Faction.ERASERS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), eventId, List.of(detonatorId), ERA),
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), eventId, List.of(detonatorId), ERA)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(2).allMatch(decision -> decision.reason() == ScoreReason.PARADOX_CASCADE_PENALTY);
        assertThat(decisions)
                .filteredOn(decision -> decision.playerId().equals(detonatorId))
                .singleElement()
                .satisfies(decision -> assertThat(decision.multiplier()).isEqualTo(1));
        assertThat(decisions)
                .filteredOn(decision -> decision.playerId().equals(otherId))
                .singleElement()
                .satisfies(decision -> assertThat(decision.multiplier()).isEqualTo(2));
    }

    @Nested
    @DisplayName("while Detonate contests Stabilize")
    class ContestedCascade {

        final EraScoreEvaluator contested =
                new EraScoreEvaluator(ScoreRulesTestValues.rules(), ScoreRulesTestValues.paradoxRules(true));

        @Test
        @DisplayName("every player pays the base penalty and the detonator also pays PARADOX_DETONATED")
        void detonatorPaysExtra() {
            var detonatorId = UUID.randomUUID();
            var otherId = UUID.randomUUID();
            var context = cascadeContext(detonatorId, otherId, List.of(detonatorId));

            var decisions = contested.evaluate(context, List.of());

            assertThat(decisions)
                    .extracting(
                            PlayerScoreDecision::playerId, PlayerScoreDecision::reason, PlayerScoreDecision::multiplier)
                    .containsExactlyInAnyOrder(
                            tuple(detonatorId, ScoreReason.PARADOX_CASCADE_PENALTY, 1),
                            tuple(detonatorId, ScoreReason.PARADOX_DETONATED, 1),
                            tuple(otherId, ScoreReason.PARADOX_CASCADE_PENALTY, 1));
        }

        @Test
        @DisplayName("a cascade with no detonator charges nobody PARADOX_DETONATED")
        void noDetonatorNoExtra() {
            var firstId = UUID.randomUUID();
            var secondId = UUID.randomUUID();
            var context = cascadeContext(firstId, secondId, List.of());

            var decisions = contested.evaluate(context, List.of());

            assertThat(decisions)
                    .extracting(PlayerScoreDecision::reason, PlayerScoreDecision::multiplier)
                    .containsOnly(tuple(ScoreReason.PARADOX_CASCADE_PENALTY, 1));
        }

        private EraScoringContext cascadeContext(UUID firstId, UUID secondId, List<UUID> detonators) {
            return new EraScoringContext(
                    GAME_ID,
                    ERA,
                    List.of(new PlayerFaction(firstId, Faction.ERASERS), new PlayerFaction(secondId, Faction.WEAVERS)),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of(new ParadoxCascadeScoringFact(UUID.randomUUID(), UUID.randomUUID(), detonators, ERA)),
                    Set.of());
        }
    }

    @Test
    @DisplayName("a single DETONATE costs the detonator the base penalty and doubles it for everyone else")
    void singleDetonateCostsBaseAndDoublesOthers() {
        var detonatorId = UUID.randomUUID();
        var otherId1 = UUID.randomUUID();
        var otherId2 = UUID.randomUUID();
        var paradoxId = UUID.randomUUID();
        var affectedEventId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(
                        new PlayerFaction(detonatorId, Faction.PROPHETS),
                        new PlayerFaction(otherId1, Faction.ERASERS),
                        new PlayerFaction(otherId2, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ParadoxCascadeScoringFact(paradoxId, affectedEventId, List.of(detonatorId), ERA)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        var cascadeDecisions = decisions.stream()
                .filter(d -> d.reason() == ScoreReason.PARADOX_CASCADE_PENALTY)
                .toList();
        assertThat(cascadeDecisions)
                .hasSize(3)
                .extracting(PlayerScoreDecision::playerId)
                .containsExactlyInAnyOrder(detonatorId, otherId1, otherId2);
        assertThat(cascadeDecisions)
                .filteredOn(d -> d.playerId().equals(detonatorId))
                .singleElement()
                .satisfies(d -> assertThat(d.multiplier()).isEqualTo(1));
        assertThat(cascadeDecisions)
                .filteredOn(d -> !d.playerId().equals(detonatorId))
                .allMatch(d -> d.multiplier() == 2);
    }

    @Test
    @DisplayName("multiple DETONATEs on the same cascade cost the base penalty and never exceed double")
    void multipleDetonatesCostBaseAndCapAtDouble() {
        var detonatorId1 = UUID.randomUUID();
        var detonatorId2 = UUID.randomUUID();
        var otherId = UUID.randomUUID();
        var paradoxId = UUID.randomUUID();
        var affectedEventId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(
                        new PlayerFaction(detonatorId1, Faction.PROPHETS),
                        new PlayerFaction(detonatorId2, Faction.ERASERS),
                        new PlayerFaction(otherId, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ParadoxCascadeScoringFact(
                        paradoxId, affectedEventId, List.of(detonatorId1, detonatorId2), ERA)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        var cascadeDecisions = decisions.stream()
                .filter(d -> d.reason() == ScoreReason.PARADOX_CASCADE_PENALTY)
                .toList();
        assertThat(cascadeDecisions).hasSize(3);
        assertThat(cascadeDecisions)
                .filteredOn(d -> d.playerId().equals(otherId))
                .singleElement()
                .satisfies(d -> assertThat(d.multiplier()).isEqualTo(2));
        assertThat(cascadeDecisions)
                .filteredOn(d -> !d.playerId().equals(otherId))
                .hasSize(2)
                .allMatch(d -> d.multiplier() == 1);
    }

    @ParameterizedTest(name = "{0} players all detonate")
    @ValueSource(ints = {3, 4, 5})
    @DisplayName("an all-DETONATE cascade charges every player the base penalty")
    void allDetonatorsPayBasePenalty(int playerCount) {
        var playerIds = IntStream.range(0, playerCount)
                .mapToObj(ignored -> UUID.randomUUID())
                .toList();
        var players = playerIds.stream()
                .map(id -> new PlayerFaction(id, Faction.ACTIVISTS))
                .toList();
        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                players,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ParadoxCascadeScoringFact(UUID.randomUUID(), UUID.randomUUID(), playerIds, ERA)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions)
                .hasSize(playerCount)
                .allMatch(d -> d.reason() == ScoreReason.PARADOX_CASCADE_PENALTY)
                .allMatch(d -> d.multiplier() == 1)
                .extracting(PlayerScoreDecision::playerId)
                .containsExactlyInAnyOrderElementsOf(playerIds);
    }

    @Test
    @DisplayName("each distinct cascaded event is charged once even when one has multiple findings")
    void multipleCascadedEventsEachChargeOnce() {
        var detonatorId = UUID.randomUUID();
        var otherIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var players = IntStream.range(0, 5)
                .mapToObj(index ->
                        new PlayerFaction(index == 0 ? detonatorId : otherIds.get(index - 1), Faction.ACTIVISTS))
                .toList();
        var firstEvent = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                players,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), firstEvent, List.of(detonatorId), ERA),
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), firstEvent, List.of(detonatorId), ERA),
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), UUID.randomUUID(), List.of(), ERA),
                        new ParadoxCascadeScoringFact(UUID.randomUUID(), UUID.randomUUID(), List.of(), ERA)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(15).allMatch(d -> d.reason() == ScoreReason.PARADOX_CASCADE_PENALTY);
        assertThat(decisions)
                .filteredOn(d -> d.playerId().equals(detonatorId))
                .hasSize(3)
                .allMatch(d -> d.multiplier() == 1);
        for (var otherId : otherIds) {
            assertThat(decisions)
                    .filteredOn(d -> d.playerId().equals(otherId))
                    .hasSize(3)
                    .extracting(PlayerScoreDecision::multiplier)
                    .containsExactlyInAnyOrder(1, 1, 2);
        }
    }

    @Test
    @DisplayName("paradox-cascade decision is stamped with the fact's own era, not the scoring pass's era")
    void paradoxCascadeDecisionUsesFactsOwnEra() {
        var playerId = UUID.randomUUID();
        var scoringPassEra = 3;
        var factOwnEra = 2;

        var context = new EraScoringContext(
                GAME_ID,
                scoringPassEra,
                List.of(new PlayerFaction(playerId, Faction.PROPHETS)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ParadoxCascadeScoringFact(UUID.randomUUID(), UUID.randomUUID(), List.of(), factOwnEra)),
                Set.of());

        var decisions = evaluator.evaluate(context, List.of());

        assertThat(decisions).hasSize(1);
        assertThat(decisions.get(0).eraNumber()).isEqualTo(factOwnEra);
    }

    @Nested
    @DisplayName("written outcome shields its Annihilate")
    class WrittenOutcomeShield {

        final UUID prophetId = UUID.randomUUID();
        final UUID eraserId = UUID.randomUUID();
        final UUID eventId = UUID.randomUUID();
        final UUID o1 = UUID.randomUUID();
        final UUID o2 = UUID.randomUUID();
        final UUID o3 = UUID.randomUUID();

        @Test
        @DisplayName("Foresight and Annihilate on the leader in the same round — neither side scores")
        void sameRoundShieldsBothSides() {
            var context = context(new EventOutcomeFact(eventId, o2, o1, 2), annihilation(o1, 2, true), List.of());

            assertThat(evaluator.evaluate(context, won(o2))).isEmpty();
        }

        @Test
        @DisplayName("Foresight in Round 1, Annihilate in Round 2 — neither side scores")
        void earlierWritingShields() {
            var context = context(new EventOutcomeFact(eventId, o2, o1, 1), annihilation(o1, 2, true), List.of());

            assertThat(evaluator.evaluate(context, won(o2))).isEmpty();
        }

        @Test
        @DisplayName("Annihilate in Round 2, Foresight in Round 3 — not shielded: +3 and -2")
        void laterWritingDoesNotShield() {
            var context = context(new EventOutcomeFact(eventId, o2, o1, 3), annihilation(o1, 2, true), List.of());

            assertThat(evaluator.evaluate(context, won(o2)))
                    .extracting(PlayerScoreDecision::playerId, PlayerScoreDecision::reason)
                    .containsExactlyInAnyOrder(
                            tuple(eraserId, ScoreReason.ANNIHILATED_OUTCOME),
                            tuple(prophetId, ScoreReason.EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN));
        }

        @Test
        @DisplayName("Annihilate on a non-written outcome — not shielded: +3 and +4")
        void otherOutcomeIsNotShielded() {
            var context = context(new EventOutcomeFact(eventId, o2, o2, 2), annihilation(o1, 2, true), List.of());

            assertThat(evaluator.evaluate(context, won(o2)))
                    .extracting(PlayerScoreDecision::playerId, PlayerScoreDecision::reason)
                    .containsExactlyInAnyOrder(
                            tuple(eraserId, ScoreReason.ANNIHILATED_OUTCOME),
                            tuple(prophetId, ScoreReason.EVENT_RESOLVED_AS_WRITTEN));
        }

        @Test
        @DisplayName("Fulfillment on a shielded writing expires — no +8 and no -2")
        void fulfillmentExpiresWithTheWriting() {
            var context = context(
                    new EventOutcomeFact(eventId, o2, o1, 1),
                    annihilation(o1, 3, true),
                    List.of(new FulfillmentDeclarationFact(prophetId, eventId)));

            assertThat(evaluator.evaluate(context, won(o2))).isEmpty();
        }

        @Test
        @DisplayName("shielded erasure of a trailing written outcome — neither side scores")
        void trailingWrittenOutcomeIsShielded() {
            var context = context(new EventOutcomeFact(eventId, o1, o3, 2), annihilation(o3, 2, false), List.of());

            assertThat(evaluator.evaluate(context, won(o1))).isEmpty();
        }

        @Test
        @DisplayName("Foresight cancelled by Nullify writes nothing — the Eraser scores, the Prophet does not")
        void cancelledForesightWritesNothing() {
            var context = context(new EventOutcomeFact(eventId, o2, null, null), annihilation(o1, 2, true), List.of());

            assertThat(evaluator.evaluate(context, won(o2)))
                    .extracting(PlayerScoreDecision::playerId, PlayerScoreDecision::reason)
                    .containsExactly(tuple(eraserId, ScoreReason.ANNIHILATED_OUTCOME));
        }

        @Test
        @DisplayName("rule switched off — scoring is as before: +3 and -2")
        void ruleOffScoresAsBefore() {
            var unshielded = new EraScoreEvaluator(ScoreRulesTestValues.rules(false), UNCONTESTED);
            var context = context(new EventOutcomeFact(eventId, o2, o1, 2), annihilation(o1, 2, true), List.of());

            assertThat(unshielded.evaluate(context, won(o2)))
                    .extracting(PlayerScoreDecision::playerId, PlayerScoreDecision::reason)
                    .containsExactlyInAnyOrder(
                            tuple(eraserId, ScoreReason.ANNIHILATED_OUTCOME),
                            tuple(prophetId, ScoreReason.EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN));
        }

        @Test
        @DisplayName("the Prophet's other written event still scores")
        void otherWrittenEventStillScores() {
            var otherEventId = UUID.randomUUID();
            var otherOutcome = UUID.randomUUID();
            var context = new EraScoringContext(
                    GAME_ID,
                    ERA,
                    players(),
                    List.of(
                            new EventOutcomeFact(eventId, o2, o1, 2),
                            new EventOutcomeFact(otherEventId, otherOutcome, otherOutcome, 1)),
                    List.of(),
                    List.of(),
                    List.of(annihilation(o1, 2, true)),
                    List.of(),
                    List.of(),
                    List.of(),
                    Set.of());

            var decisions = evaluator.evaluate(
                    context,
                    List.of(
                            new OutcomeApplied(GAME_ID, ERA, eventId, o2, List.of(), List.of(o1)),
                            new OutcomeApplied(GAME_ID, ERA, otherEventId, otherOutcome, List.of(), List.of())));

            assertThat(decisions)
                    .extracting(PlayerScoreDecision::playerId, PlayerScoreDecision::reason)
                    .containsExactly(tuple(prophetId, ScoreReason.EVENT_RESOLVED_AS_WRITTEN));
        }

        private EraScoringContext context(
                EventOutcomeFact event, AnnihilationFact annihilation, List<FulfillmentDeclarationFact> fulfillments) {
            return new EraScoringContext(
                    GAME_ID,
                    ERA,
                    players(),
                    List.of(event),
                    List.of(),
                    List.of(),
                    List.of(annihilation),
                    fulfillments,
                    List.of(),
                    List.of(),
                    Set.of());
        }

        private List<PlayerFaction> players() {
            return List.of(
                    new PlayerFaction(prophetId, Faction.PROPHETS), new PlayerFaction(eraserId, Faction.ERASERS));
        }

        private AnnihilationFact annihilation(UUID outcomeId, int roundNumber, boolean wasLeading) {
            return new AnnihilationFact(eventId, outcomeId, eraserId, roundNumber, true, wasLeading);
        }

        // Every erasure in these cases changed the winner, so only the shield decides the Eraser's credit.
        private List<OutcomeApplied> won(UUID winningOutcomeId) {
            return List.of(new OutcomeApplied(GAME_ID, ERA, eventId, winningOutcomeId, List.of(), List.of(o1, o3)));
        }
    }

    @Nested
    @DisplayName("an Annihilate credits only an erasure that changed the winner")
    class AnnihilationConsequence {

        final UUID eraserId = UUID.randomUUID();
        final UUID eventId = UUID.randomUUID();
        final UUID first = UUID.randomUUID();
        final UUID third = UUID.randomUUID();

        @Test
        @DisplayName("the outcome lists the erased leader — one ANNIHILATED_OUTCOME")
        void listedErasureScores() {
            var context = context(annihilation(eventId, third));

            assertThat(evaluator.evaluate(context, List.of(outcome(eventId, List.of(third)))))
                    .extracting(PlayerScoreDecision::playerId, PlayerScoreDecision::reason)
                    .containsExactly(tuple(eraserId, ScoreReason.ANNIHILATED_OUTCOME));
        }

        @Test
        @DisplayName("the outcome lists no erasure — a wasted erasure, no credit")
        void emptyListScoresNothing() {
            var context = context(annihilation(eventId, third));

            assertThat(evaluator.evaluate(context, List.of(outcome(eventId, List.of()))))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATION_WASTED);
        }

        @Test
        @DisplayName("the outcome lists another outcome's erasure — a wasted erasure, no credit")
        void otherListedErasureScoresNothing() {
            var context = context(annihilation(eventId, third));

            assertThat(evaluator.evaluate(context, List.of(outcome(eventId, List.of(UUID.randomUUID())))))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATION_WASTED);
        }

        @Test
        @DisplayName("an older producer sent no list — the earlier rule applies")
        void absentListKeepsTheEarlierRule() {
            var context = context(annihilation(eventId, third));

            assertThat(evaluator.evaluate(context, List.of(outcome(eventId, null))))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATED_OUTCOME);
        }

        @Test
        @DisplayName("rule switched off — an empty list still scores, as before")
        void ruleOffScoresAsBefore() {
            var withoutConsequence = new EraScoreEvaluator(ScoreRulesTestValues.rules(true, false), UNCONTESTED);
            var context = context(annihilation(eventId, third));

            assertThat(withoutConsequence.evaluate(context, List.of(outcome(eventId, List.of()))))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATED_OUTCOME);
        }

        @Test
        @DisplayName("rule switched off — an erasure on an event without an applied outcome still scores, as before")
        void ruleOffIgnoresMissingOutcome() {
            var withoutConsequence = new EraScoreEvaluator(ScoreRulesTestValues.rules(true, false), UNCONTESTED);
            var context = context(annihilation(eventId, third));

            assertThat(withoutConsequence.evaluate(context, List.of()))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATED_OUTCOME);
        }

        @Test
        @DisplayName("two erasures on different events, only one listed — exactly one credit and one wasted")
        void onlyTheListedOfTwoErasuresScores() {
            var otherEventId = UUID.randomUUID();
            var otherErased = UUID.randomUUID();
            var context = context(annihilation(eventId, third), annihilation(otherEventId, otherErased));

            var decisions = evaluator.evaluate(
                    context, List.of(outcome(eventId, List.of(third)), outcome(otherEventId, List.of())));

            assertThat(decisions)
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactlyInAnyOrder(ScoreReason.ANNIHILATED_OUTCOME, ScoreReason.ANNIHILATION_WASTED);
        }

        @Test
        @DisplayName("an erasure is matched against its own event's outcome, not another event's list")
        void listOfAnotherEventDoesNotCredit() {
            var otherEventId = UUID.randomUUID();
            var context = context(annihilation(eventId, third));

            var decisions = evaluator.evaluate(
                    context, List.of(outcome(eventId, List.of()), outcome(otherEventId, List.of(third))));

            assertThat(decisions)
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATION_WASTED);
        }

        @Test
        @DisplayName("the event has no applied outcome (cascaded) — a wasted erasure, no credit")
        void eventWithoutOutcomeScoresNothing() {
            var context = context(annihilation(eventId, third));

            assertThat(evaluator.evaluate(context, List.of()))
                    .extracting(PlayerScoreDecision::reason)
                    .containsExactly(ScoreReason.ANNIHILATION_WASTED);
        }

        @Test
        @DisplayName("a shielded erasure is not wasted")
        void shieldedErasureIsNotWasted() {
            var context = new EraScoringContext(
                    GAME_ID,
                    ERA,
                    List.of(new PlayerFaction(eraserId, Faction.ERASERS)),
                    List.of(new EventOutcomeFact(eventId, UUID.randomUUID(), third, 1)),
                    List.of(),
                    List.of(),
                    List.of(annihilation(eventId, third)),
                    List.of(),
                    List.of(),
                    List.of(),
                    Set.of());

            assertThat(evaluator.evaluate(context, List.of(outcome(eventId, List.of()))))
                    .isEmpty();
        }

        @Test
        @DisplayName("a non-leading erasure scores nothing even when listed")
        void listedNonLeaderScoresNothing() {
            var context = context(new AnnihilationFact(eventId, first, eraserId, 2, true, false));

            assertThat(evaluator.evaluate(context, List.of(outcome(eventId, List.of(first)))))
                    .isEmpty();
        }

        private EraScoringContext context(AnnihilationFact... annihilations) {
            return new EraScoringContext(
                    GAME_ID,
                    ERA,
                    List.of(new PlayerFaction(eraserId, Faction.ERASERS)),
                    List.of(new EventOutcomeFact(eventId, first, null, null)),
                    List.of(),
                    List.of(),
                    List.of(annihilations),
                    List.of(),
                    List.of(),
                    List.of(),
                    Set.of());
        }

        private AnnihilationFact annihilation(UUID onEventId, UUID erasedOutcomeId) {
            return new AnnihilationFact(onEventId, erasedOutcomeId, eraserId, 2, true, true);
        }

        private OutcomeApplied outcome(UUID ofEventId, List<UUID> consequentialErasures) {
            return new OutcomeApplied(GAME_ID, ERA, ofEventId, first, List.of(), consequentialErasures);
        }
    }

    private static OutcomeApplied outcomeListing(UUID eventId, UUID erasedOutcomeId) {
        return new OutcomeApplied(GAME_ID, ERA, eventId, UUID.randomUUID(), List.of(), List.of(erasedOutcomeId));
    }
}
