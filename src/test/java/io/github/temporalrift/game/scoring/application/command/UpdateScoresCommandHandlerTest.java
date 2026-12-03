package io.github.temporalrift.game.scoring.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.context.ApplicationEventPublisher;

import io.github.temporalrift.game.scoring.ScoreRulesTestValues;
import io.github.temporalrift.game.scoring.domain.context.ActionScoringFact;
import io.github.temporalrift.game.scoring.domain.context.ChainScoringFact;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContext;
import io.github.temporalrift.game.scoring.domain.context.EventOutcomeFact;
import io.github.temporalrift.game.scoring.domain.context.ParadoxCascadeScoringFact;
import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.context.PlayerFaction;
import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.playerscore.PlayerScore;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreEntry;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.PlayerScoreRepository;
import io.github.temporalrift.game.scoring.domain.port.out.RevisionistExposureRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoreRulesPort;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationRecorded;
import io.github.temporalrift.game.shared.domain.event.ActivistDeclarationResolved;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@DisplayName("UpdateScoresCommandHandler")
class UpdateScoresCommandHandlerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final int ERA = 1;
    static final int FINAL_ERA = 5;

    final List<DomainEventEnvelope> publishedEnvelopes = new ArrayList<>();
    final RecordingEraScoreRepository eraScores = new RecordingEraScoreRepository();
    final List<Object> internalEvents = new ArrayList<>();

    ScoringEventPublisher scoringPublisher = publishedEnvelopes::add;
    ApplicationEventPublisher appPublisher = internalEvents::add;
    static final List<Faction> OPPONENTS_OF_THREE = List.of(Faction.ACTIVISTS, Faction.WEAVERS);

    final FakeRevisionistExposureRepository exposures = new FakeRevisionistExposureRepository();
    final GameRulesPort gameRules = new FinalEraRules();

    @Test
    @DisplayName("creates new PlayerScore aggregates for players with no existing score rows")
    void createsNewAggregatesForMissingPlayers() {
        var playerId = UUID.randomUUID();
        var context = contextWithEraserPlayer(playerId);

        var savedScores = new ArrayList<PlayerScore>();
        PlayerScoreRepository repo = new FakePlayerScoreRepository(List.of(), savedScores);
        EraScoringContextRepository ctxRepo = new FakeEraScoringContextRepository(context);

        var handler = new UpdateScoresCommandHandler(
                repo,
                ctxRepo,
                new EraScoreEvaluator(ScoreRulesTestValues.rules(), ScoreRulesTestValues.paradoxRules(false)),
                exposures,
                gameRules,
                scoreRules(),
                scoringPublisher,
                eraScores,
                appPublisher,
                Clock.systemUTC());
        handler.handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        assertThat(savedScores).hasSize(1);
        assertThat(savedScores.get(0).playerId()).isEqualTo(playerId);
        assertThat(savedScores.get(0).faction()).isEqualTo(Faction.ERASERS);
    }

    @Test
    @DisplayName("publishes exactly one ScoresUpdated envelope and one typed event per command")
    void publishesExactlyOneScoresUpdated() {
        var playerId = UUID.randomUUID();
        var context = contextWithEraserPlayer(playerId);

        var handler = handler(context, List.<PlayerScore>of());
        handler.handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        assertThat(publishedEnvelopes).hasSize(1);
        assertThat(internalEvents).hasSize(1);
        assertThat(internalEvents.get(0)).isInstanceOf(ScoresUpdated.class);
    }

    @Test
    @DisplayName("includes all context players in ScoresUpdated including players with no score decision")
    void includesAllPlayersInEvent() {
        var weaverId = UUID.randomUUID();
        var eraserId = UUID.randomUUID();
        var chainId = UUID.randomUUID();

        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(weaverId, Faction.WEAVERS), new PlayerFaction(eraserId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(UUID.randomUUID(), UUID.randomUUID(), null, null)),
                List.of(),
                List.of(new ChainScoringFact(weaverId, chainId, ScoreReason.CHAIN_COMPLETED, ERA)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var handler = handler(context, List.<PlayerScore>of());
        handler.handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        var event = (ScoresUpdated) internalEvents.get(0);
        assertThat(event.updates()).hasSize(2);

        var weaverUpdate = event.updates().stream()
                .filter(u -> u.playerId().equals(weaverId))
                .findFirst()
                .orElseThrow();
        assertThat(weaverUpdate.pointsDelta()).isEqualTo(10);
        assertThat(weaverUpdate.newTotal()).isEqualTo(10);

        var eraserUpdate = event.updates().stream()
                .filter(u -> u.playerId().equals(eraserId))
                .findFirst()
                .orElseThrow();
        assertThat(eraserUpdate.pointsDelta()).isZero();
        assertThat(eraserUpdate.reason()).isEqualTo("NO_SCORE_CHANGE");
        assertThat(eraserUpdate.newTotal()).isZero();
    }

    @Test
    @DisplayName("ScoresUpdated newTotal preserves negative totals without flooring")
    void negativeNewTotalIsPreserved() {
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

        var handler = handler(context, List.<PlayerScore>of());
        handler.handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        var event = (ScoresUpdated) internalEvents.get(0);
        var update = event.updates().get(0);
        assertThat(update.newTotal()).isEqualTo(-3);
        assertThat(update.pointsDelta()).isEqualTo(-3);
    }

    @Test
    @DisplayName("an all-DETONATE cascade deducts two points from every player's score")
    void allDetonatorsReceiveBaseCascadePenalty() {
        var playerIds = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var players = playerIds.stream()
                .map(playerId -> new PlayerFaction(playerId, Faction.ACTIVISTS))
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
        var savedScores = new ArrayList<PlayerScore>();

        handler(context, List.of(), scoreRules(), savedScores)
                .handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        assertThat(savedScores).hasSize(4).allSatisfy(score -> {
            assertThat(score.totalScore()).isEqualTo(-2);
            assertThat(score.history()).singleElement().satisfies(entry -> {
                assertThat(entry.reason()).isEqualTo(ScoreReason.PARADOX_CASCADE_PENALTY);
                assertThat(entry.pointsDelta()).isEqualTo(-2);
            });
        });
        var event = (ScoresUpdated) internalEvents.get(0);
        assertThat(event.updates()).hasSize(4).allSatisfy(update -> {
            assertThat(update.pointsDelta()).isEqualTo(-2);
            assertThat(update.newTotal()).isEqualTo(-2);
        });
    }

    @Test
    @DisplayName("applies scoring to existing PlayerScore aggregates loaded from repository")
    void appliesScoringToExistingAggregates() {
        var activistId = UUID.randomUUID();
        var existingScore =
                PlayerScore.reconstitute(UUID.randomUUID(), GAME_ID, activistId, Faction.ACTIVISTS, 4, List.of());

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

        var savedScores = new ArrayList<PlayerScore>();
        PlayerScoreRepository repo = new FakePlayerScoreRepository(List.of(existingScore), savedScores);
        EraScoringContextRepository ctxRepo = new FakeEraScoringContextRepository(context);

        var handler = new UpdateScoresCommandHandler(
                repo,
                ctxRepo,
                new EraScoreEvaluator(ScoreRulesTestValues.rules(), ScoreRulesTestValues.paradoxRules(false)),
                exposures,
                gameRules,
                scoreRules(),
                scoringPublisher,
                eraScores,
                appPublisher,
                Clock.systemUTC());
        handler.handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        var event = (ScoresUpdated) internalEvents.get(0);
        var update = event.updates().get(0);
        assertThat(update.newTotal()).isEqualTo(9); // 4 + 5 (DECLARED_OUTCOME_WON)
        assertThat(update.pointsDelta()).isEqualTo(5);
    }

    @Test
    @DisplayName("uses the configured score delta for a scoring decision")
    void usesConfiguredScoreDelta() {
        var weaverId = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(weaverId, Faction.WEAVERS)),
                List.of(),
                List.of(),
                List.of(new ChainScoringFact(weaverId, UUID.randomUUID(), ScoreReason.CHAIN_COMPLETED, ERA)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());

        var savedScores = new ArrayList<PlayerScore>();
        var scoreRules = new ScoreRulesPort() {
            @Override
            public int pointsDelta(ScoreReason reason) {
                return reason == ScoreReason.CHAIN_COMPLETED ? 12 : 0;
            }

            @Override
            public boolean writtenOutcomeShieldsAnnihilation() {
                return true;
            }

            @Override
            public boolean exposeRequiresDeclaredEvent() {
                return true;
            }

            @Override
            public boolean annihilationRequiresConsequence() {
                return true;
            }

            @Override
            public boolean erasedOutcomeVoidsBets() {
                return true;
            }

            @Override
            public List<List<ScoreReason>> creditGroups() {
                return List.of();
            }

            @Override
            public boolean mimicRequiresCopiedTransfer() {
                return false;
            }
        };
        var handler = handler(context, List.of(), scoreRules, savedScores);

        handler.handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        assertThat(savedScores).singleElement().satisfies(score -> {
            assertThat(score.totalScore()).isEqualTo(12);
            assertThat(score.history())
                    .singleElement()
                    .satisfies(entry -> assertThat(entry.pointsDelta()).isEqualTo(12));
        });
    }

    @Test
    @DisplayName(
            "a grouped reason repeated in the era is credited once and the repeat is a zero-point suppressed entry")
    void exclusiveCreditGroupSuppressesTheRepeat() {
        var activistId = UUID.randomUUID();
        var idleId = UUID.randomUUID();
        var context = new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(activistId, Faction.ACTIVISTS), new PlayerFaction(idleId, Faction.WEAVERS)),
                List.of(),
                List.of(
                        new ActionScoringFact(activistId, Faction.ACTIVISTS, ScoreReason.DECLARED_OUTCOME_WON),
                        new ActionScoringFact(activistId, Faction.ACTIVISTS, ScoreReason.DECLARED_OUTCOME_WON)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());
        var savedScores = new ArrayList<PlayerScore>();
        var rules = ScoreRulesTestValues.rules(Map.of(), List.of(List.of(ScoreReason.DECLARED_OUTCOME_WON)), false);

        handler(context, List.of(), rules, savedScores).handle(new UpdateEraScoresCommand(GAME_ID, ERA, List.of()));

        var activist = savedScores.stream()
                .filter(score -> score.playerId().equals(activistId))
                .findFirst()
                .orElseThrow();
        assertThat(activist.totalScore()).isEqualTo(5);
        assertThat(activist.history())
                .extracting(ScoreEntry::reason, ScoreEntry::pointsDelta, ScoreEntry::suppressedBy)
                .containsExactly(
                        tuple(ScoreReason.DECLARED_OUTCOME_WON, 5, null),
                        tuple(ScoreReason.DECLARED_OUTCOME_WON, 0, ScoreReason.DECLARED_OUTCOME_WON));

        var updates = ((ScoresUpdated) internalEvents.getFirst())
                .updates().stream()
                        .filter(update -> update.playerId().equals(activistId))
                        .toList();
        assertThat(updates)
                .extracting(
                        ScoresUpdated.ScoreUpdate::pointsDelta,
                        ScoresUpdated.ScoreUpdate::suppressedBy,
                        ScoresUpdated.ScoreUpdate::newTotal)
                .containsExactly(tuple(5, null, 5), tuple(0, "DECLARED_OUTCOME_WON", 5));

        assertThat(eraScores.byEra.get(ERA)).containsExactlyInAnyOrderEntriesOf(Map.of(activistId, 5, idleId, 0));
    }

    @Test
    @DisplayName("stamps player_score_history with the chain fact's own era, not the scoring pass's era")
    void chainFactHistoryEntryUsesFactsOwnEraNotCommandEra() {
        var weaverId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var scoringPassEra = 3;
        var factOwnEra = 1;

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

        var savedScores = new ArrayList<PlayerScore>();
        PlayerScoreRepository repo = new FakePlayerScoreRepository(List.of(), savedScores);
        EraScoringContextRepository ctxRepo = new FakeEraScoringContextRepository(context);

        var handler = new UpdateScoresCommandHandler(
                repo,
                ctxRepo,
                new EraScoreEvaluator(ScoreRulesTestValues.rules(), ScoreRulesTestValues.paradoxRules(false)),
                exposures,
                gameRules,
                scoreRules(),
                scoringPublisher,
                eraScores,
                appPublisher,
                Clock.systemUTC());
        handler.handle(new UpdateEraScoresCommand(GAME_ID, scoringPassEra, List.of()));

        assertThat(savedScores).hasSize(1);
        assertThat(savedScores.get(0).history()).hasSize(1);
        assertThat(savedScores.get(0).history().get(0).eraNumber()).isEqualTo(factOwnEra);
    }

    @Test
    @DisplayName("final era — an untraced Revisionist receives MIMIC_NEVER_TRACED with the era's scores")
    void finalEra_awardsUntracedRevisionist() {
        var revisionistId = UUID.randomUUID();
        var existing = new PlayerScore(UUID.randomUUID(), GAME_ID, revisionistId, Faction.REVISIONISTS);
        existing.apply(1, ScoreReason.SECRET_OUTCOME_WON, 15);
        var savedScores = new ArrayList<PlayerScore>();

        handler(
                        concealmentContext(FINAL_ERA, revisionistId, OPPONENTS_OF_THREE),
                        List.of(existing),
                        scoreRules(),
                        savedScores)
                .handle(new UpdateEraScoresCommand(GAME_ID, FINAL_ERA, List.of()));

        var update = revisionistUpdate(revisionistId);
        assertThat(update.reason()).isEqualTo("MIMIC_NEVER_TRACED");
        assertThat(update.pointsDelta()).isEqualTo(6);
        assertThat(update.newTotal())
                .as("the bonus lands before the era-end victory check reads the total")
                .isEqualTo(21);
        assertThat(savedScores.stream()
                        .filter(score -> score.playerId().equals(revisionistId))
                        .findFirst()
                        .orElseThrow()
                        .history()
                        .getLast()
                        .eraNumber())
                .isEqualTo(FINAL_ERA);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("revisionistFactionSets")
    @DisplayName("final era — every faction set pays an untraced Revisionist")
    void finalEra_everyFactionSetPaysUntracedRevisionist(String label, List<Faction> opponents) {
        var revisionistId = UUID.randomUUID();

        handler(concealmentContext(FINAL_ERA, revisionistId, opponents), List.of())
                .handle(new UpdateEraScoresCommand(GAME_ID, FINAL_ERA, List.of()));

        assertThat(revisionistUpdate(revisionistId).reason()).isEqualTo("MIMIC_NEVER_TRACED");
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("revisionistFactionSets")
    @DisplayName("final era — every faction set withholds the bonus from a Revisionist whose Mimic was traced")
    void finalEra_everyFactionSetWithholdsBonusFromTracedRevisionist(String label, List<Faction> opponents) {
        var revisionistId = UUID.randomUUID();
        exposures.recordExposure(GAME_ID, revisionistId);

        handler(concealmentContext(FINAL_ERA, revisionistId, opponents), List.of())
                .handle(new UpdateEraScoresCommand(GAME_ID, FINAL_ERA, List.of()));

        assertThat(revisionistUpdate(revisionistId).reason()).isEqualTo("NO_SCORE_CHANGE");
    }

    @Test
    @DisplayName("earlier era — no Revisionist receives the bonus")
    void earlierEra_awardsNothing() {
        var revisionistId = UUID.randomUUID();

        handler(concealmentContext(FINAL_ERA - 1, revisionistId, OPPONENTS_OF_THREE), List.of())
                .handle(new UpdateEraScoresCommand(GAME_ID, FINAL_ERA - 1, List.of()));

        assertThat(revisionistUpdate(revisionistId).reason()).isEqualTo("NO_SCORE_CHANGE");
    }

    static Stream<Arguments> revisionistFactionSets() {
        return Stream.of(
                Arguments.of("3 players, Activist and Weaver", OPPONENTS_OF_THREE),
                Arguments.of("3 players, Eraser and Prophet", List.of(Faction.ERASERS, Faction.PROPHETS)),
                Arguments.of(
                        "4 players, Activist, Weaver and Eraser",
                        List.of(Faction.ACTIVISTS, Faction.WEAVERS, Faction.ERASERS)),
                Arguments.of(
                        "4 players, Eraser, Prophet and Weaver",
                        List.of(Faction.ERASERS, Faction.PROPHETS, Faction.WEAVERS)),
                Arguments.of(
                        "5 players", List.of(Faction.ACTIVISTS, Faction.WEAVERS, Faction.ERASERS, Faction.PROPHETS)));
    }

    private EraScoringContext concealmentContext(int eraNumber, UUID revisionistId, List<Faction> opponents) {
        var players = new ArrayList<PlayerFaction>();
        players.add(new PlayerFaction(revisionistId, Faction.REVISIONISTS));
        opponents.forEach(faction -> players.add(new PlayerFaction(UUID.randomUUID(), faction)));
        return new EraScoringContext(
                GAME_ID,
                eraNumber,
                List.copyOf(players),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());
    }

    private ScoresUpdated.ScoreUpdate revisionistUpdate(UUID revisionistId) {
        return ((ScoresUpdated) internalEvents.getFirst())
                .updates().stream()
                        .filter(update -> update.playerId().equals(revisionistId))
                        .findFirst()
                        .orElseThrow();
    }

    private EraScoringContext contextWithEraserPlayer(UUID playerId) {
        return new EraScoringContext(
                GAME_ID,
                ERA,
                List.of(new PlayerFaction(playerId, Faction.ERASERS)),
                List.of(new EventOutcomeFact(UUID.randomUUID(), UUID.randomUUID(), null, null)),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                Set.of());
    }

    private UpdateScoresCommandHandler handler(EraScoringContext context, List<PlayerScore> existingScores) {
        return handler(context, existingScores, scoreRules(), new ArrayList<>());
    }

    private UpdateScoresCommandHandler handler(
            EraScoringContext context,
            List<PlayerScore> existingScores,
            ScoreRulesPort scoreRules,
            List<PlayerScore> savedScores) {
        PlayerScoreRepository repo = new FakePlayerScoreRepository(existingScores, savedScores);
        EraScoringContextRepository ctxRepo = new FakeEraScoringContextRepository(context);
        return new UpdateScoresCommandHandler(
                repo,
                ctxRepo,
                // One rules instance for both, so a test's rule choice reaches the evaluator too.
                new EraScoreEvaluator(scoreRules, ScoreRulesTestValues.paradoxRules(false)),
                exposures,
                gameRules,
                scoreRules,
                scoringPublisher,
                eraScores,
                appPublisher,
                Clock.systemUTC());
    }

    private ScoreRulesPort scoreRules() {
        return ScoreRulesTestValues.rules();
    }

    static class FakeRevisionistExposureRepository implements RevisionistExposureRepository {

        private final Set<UUID> exposed = new HashSet<>();

        @Override
        public void recordExposure(UUID gameId, UUID playerId) {
            exposed.add(playerId);
        }

        @Override
        public Set<UUID> exposedPlayerIds(UUID gameId) {
            return Set.copyOf(exposed);
        }
    }

    static class FinalEraRules implements GameRulesPort {

        @Override
        public int maxEras() {
            return FINAL_ERA;
        }

        @Override
        public int actionRoundTimerSeconds(int playerCount) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public int declarationTimerSeconds(int playerCount) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public Set<SpecialAction> onceEraBudgetedSpecials() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public int sealMaxUsesPerGame() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public int annihilateEarliestRound() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public int factionBetLatestRound() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public Map<CardCategory, Integer> cardCategoryWeights() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public Map<CardGrade, Integer> cardGradeWeights() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }
    }

    static class FakePlayerScoreRepository implements PlayerScoreRepository {

        private final List<PlayerScore> existing;
        private final List<PlayerScore> saved;

        FakePlayerScoreRepository(List<PlayerScore> existing, List<PlayerScore> saved) {
            this.existing = existing;
            this.saved = saved;
        }

        @Override
        public List<PlayerScore> findAllByGameId(UUID gameId) {
            return existing;
        }

        @Override
        public List<PlayerScore> findAllByGameIdWithLock(UUID gameId) {
            return existing;
        }

        @Override
        public List<PlayerScore> saveAll(List<PlayerScore> scores) {
            saved.addAll(scores);
            return scores;
        }
    }

    static class FakeEraScoringContextRepository implements EraScoringContextRepository {

        private final EraScoringContext context;

        FakeEraScoringContextRepository(EraScoringContext context) {
            this.context = context;
        }

        @Override
        public EraScoringContext getRequired(UUID gameId, int eraNumber) {
            return context;
        }

        @Override
        public int expectedOutcomeCount(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void upsertPlayerFaction(UUID gameId, UUID playerId, Faction faction) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void upsertExpectedOutcomeCount(UUID gameId, int eraNumber, int expectedOutcomeCount) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordChainFact(UUID gameId, UUID playerId, UUID chainId, ScoreReason reason, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordParadoxCascadeFact(
                UUID gameId, int eraNumber, UUID paradoxId, UUID affectedEventId, List<UUID> detonatedByPlayerIds) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void upsertWrittenOutcome(
                UUID gameId, int eraNumber, int roundNumber, UUID eventId, UUID outcomeId, UUID playerId) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordAnnihilation(AnnihilationResolved resolution) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordActionFact(UUID gameId, int eraNumber, UUID playerId, Faction faction, ScoreReason reason) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void upsertActivistDeclaration(ActivistDeclarationRecorded declaration) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void saveEraResolutionCompleted(EraResolutionCompleted resolution) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public boolean eraResolutionCompleted(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public List<PendingEraScoringCompletion> findResolvedErasNotYetScored() {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public int requiredAppliedOutcomeCount(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public List<ActivistDeclarationResolved> resolveActivistDeclarations(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public boolean activistDeclarationsResolved(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public boolean actionFactsReady(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void markActionFactsReady(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordRevisionistAction(
                UUID gameId,
                int eraNumber,
                UUID playerId,
                SpecialAction action,
                UUID targetEventId,
                UUID targetOutcomeId) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void resolveRevisionistActions(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public boolean revisionistActionsResolved(UUID gameId, int eraNumber) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordFulfillmentDeclaration(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordStabilize(UUID gameId, int eraNumber, UUID playerId, UUID targetEventId) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordCorruptCorrelation(
                UUID gameId, int eraNumber, EraActionFactsFinalized.CorruptCorrelationFact correlation) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void confirmCorruptInversion(
                UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID cardInstanceId, boolean tookEffect) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void confirmCorruptInversionForTarget(
                UUID gameId, int eraNumber, UUID corruptingPlayerId, UUID targetEventId, boolean tookEffect) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordMimicCopy(MimicCopyResolved copy) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }

        @Override
        public void recordClearedLink(ChainLinkInvalidated invalidation) {
            throw new UnsupportedOperationException("not used by UpdateScoresCommandHandler");
        }
    }

    static class RecordingEraScoreRepository implements EraScoreRepository {

        final Map<Integer, Map<UUID, Integer>> byEra = new HashMap<>();

        @Override
        public void recordAll(UUID gameId, int eraNumber, Map<UUID, Integer> eraScores) {
            byEra.put(eraNumber, Map.copyOf(eraScores));
        }

        @Override
        public Map<UUID, Integer> findEraScores(UUID gameId, int eraNumber) {
            return byEra.getOrDefault(eraNumber, Map.of());
        }
    }
}
