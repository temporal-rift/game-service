package io.github.temporalrift.game.action.application.saga;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.InstanceOfAssertFactories.list;
import static org.assertj.core.api.InstanceOfAssertFactories.type;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;

import java.lang.reflect.RecordComponent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.application.SpecialActionAvailabilityReporter;
import io.github.temporalrift.game.action.domain.actionround.ActionFamily;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundParticipants;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlans;
import io.github.temporalrift.game.action.domain.actionround.RoundStatus;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistDeclarationMode;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistEraState;
import io.github.temporalrift.game.action.domain.activisterastate.ProbabilityInfluenceSignature;
import io.github.temporalrift.game.action.domain.event.ActionEventPayload;
import io.github.temporalrift.game.action.domain.event.ActionRoundStarted;
import io.github.temporalrift.game.action.domain.event.ActionRoundTimerExpired;
import io.github.temporalrift.game.action.domain.event.ExposeBehaviorChanged;
import io.github.temporalrift.game.action.domain.event.ExposeSignatureRevealed;
import io.github.temporalrift.game.action.domain.event.HandCardIntercepted;
import io.github.temporalrift.game.action.domain.event.InfluenceTraced;
import io.github.temporalrift.game.action.domain.event.PlayerJammed;
import io.github.temporalrift.game.action.domain.event.RoundSummaryPublished;
import io.github.temporalrift.game.action.domain.event.RoundSummaryPublished.ActionSummary;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.FutureEventDefinitionPort;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.action.domain.saga.ActionRoundSagaState;
import io.github.temporalrift.game.action.domain.saga.ActionRoundSagaStatus;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;
import io.github.temporalrift.game.shared.domain.port.out.StubExecutionEntropy;

@ExtendWith(MockitoExtension.class)
class ActionRoundSagaImplTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final int ERA_NUMBER = 1;
    static final int ROUND_NUMBER = 1;
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final UUID PLAYER_3 = UUID.randomUUID();
    static final List<UUID> PLAYER_IDS = List.of(PLAYER_1, PLAYER_2, PLAYER_3);
    static final int TIMER_SECONDS = 60;
    static final Instant TIMER_EXPIRES_AT = Instant.parse("2099-01-01T00:00:00Z");
    static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    @Mock
    ActionRoundRepository actionRoundRepository;

    @Mock
    ActivistEraStateRepository activistEraStateRepository;

    @Mock
    PlayerStateRepository playerStateRepository;

    @Mock
    ActionEventPublisher actionEventPublisher;

    @Mock
    ActionRoundSagaStateManager stateManager;

    @Mock
    GameRulesPort gameRules;

    @Mock
    FutureEventDefinitionPort futureEventDefinitionPort;

    @Mock
    ActionRoundTimerRegistry timerRegistry;

    @Mock
    SpecialActionAvailabilityReporter availabilityReporter;

    ActionRoundSagaImpl saga;

    @BeforeEach
    void setUp() {
        saga = new ActionRoundSagaImpl(
                actionRoundRepository,
                activistEraStateRepository,
                playerStateRepository,
                actionEventPublisher,
                stateManager,
                gameRules,
                futureEventDefinitionPort,
                timerRegistry,
                StubExecutionEntropy.unpredictable(),
                availabilityReporter,
                CLOCK);
    }

    private static DomainEventEnvelope envelopeWithPayload(Class<?> payloadType) {
        return argThat(envelope -> payloadType.isInstance(envelope.payload()));
    }

    private List<EraActionFactsFinalized.ExposeFact> publishedExposeFacts() {
        var published = ArgumentCaptor.forClass(Object.class);
        then(actionEventPublisher).should(atLeast(0)).publishInternally(published.capture());
        return published.getAllValues().stream()
                .filter(EraActionFactsFinalized.class::isInstance)
                .map(EraActionFactsFinalized.class::cast)
                .flatMap(facts -> facts.exposeFacts().stream())
                .toList();
    }

    private static SubmittedAction.CardAction nullify(UUID playerId, UUID targetPlayerId) {
        return new SubmittedAction.CardAction(
                playerId,
                UUID.randomUUID(),
                CardType.NULLIFY,
                CardGrade.I,
                null,
                null,
                null,
                null,
                null,
                List.of(targetPlayerId),
                null);
    }

    @Nested
    @DisplayName("start()")
    class StartTests {

        @Test
        void replayReturnsThePersistedIdentityWithoutReopening() {
            var previous = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.COMPLETED,
                    List.of(),
                    Instant.EPOCH);
            given(stateManager.lockOpening(GAME_ID, ERA_NUMBER, ROUND_NUMBER)).willReturn(Optional.of(previous));

            var result = saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_IDS, PLAYER_IDS);

            assertThat(result.created()).isFalse();
            assertThat(result.sagaId()).isEqualTo(previous.sagaId());
            then(actionRoundRepository).shouldHaveNoInteractions();
            then(actionEventPublisher).shouldHaveNoInteractions();
            then(availabilityReporter).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("creates saga state with WAITING status, saves round, and publishes ActionRoundStarted")
        void start_createsWaitingStateAndReturnsTimerMetadata() {
            // given
            given(gameRules.actionRoundTimerSeconds(PLAYER_IDS.size())).willReturn(TIMER_SECONDS);

            // when
            var result = saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_IDS, PLAYER_IDS);

            // then
            var captor = ArgumentCaptor.<UUID>captor();
            then(stateManager)
                    .should(times(1))
                    .initWaiting(
                            captor.capture(),
                            eq(GAME_ID),
                            eq(ERA_NUMBER),
                            eq(ROUND_NUMBER),
                            eq(PLAYER_IDS),
                            eq(NOW.plusSeconds(TIMER_SECONDS)));
            then(actionRoundRepository).should(times(1)).save(any(ActionRound.class));
            then(actionEventPublisher).should(times(1)).publish(envelopeWithPayload(ActionRoundStarted.class));
            then(actionEventPublisher).should(times(1)).publishInternally(any(ActionRoundStarted.class));
            assertThat(result.sagaId()).isEqualTo(captor.getValue());
            assertThat(result.timerExpiresAt()).isEqualTo(NOW.plusSeconds(TIMER_SECONDS));
        }

        @Test
        @DisplayName("reports availability only to the active players, after the round is saved")
        void start_reportsAvailabilityToActivePlayersAfterSavingTheRound() {
            given(gameRules.actionRoundTimerSeconds(PLAYER_IDS.size())).willReturn(TIMER_SECONDS);
            var active = List.of(PLAYER_1, PLAYER_2);

            saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_IDS, active);

            var order = inOrder(actionRoundRepository, availabilityReporter);
            var saved = ArgumentCaptor.forClass(ActionRound.class);
            order.verify(actionRoundRepository).save(saved.capture());
            order.verify(availabilityReporter).report(GAME_ID, ERA_NUMBER, ROUND_NUMBER, active);
            assertThat(saved.getValue().pendingPlayerIds()).containsExactlyElementsOf(active);
            then(stateManager)
                    .should()
                    .initWaiting(
                            any(),
                            eq(GAME_ID),
                            eq(ERA_NUMBER),
                            eq(ROUND_NUMBER),
                            eq(active),
                            eq(NOW.plusSeconds(TIMER_SECONDS)));
        }

        @Test
        void emptyRosterCannotPublishAnEmptyResolution() {
            assertThatIllegalArgumentException()
                    .isThrownBy(() -> saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_IDS, List.of()))
                    .withMessage("A round requires an active player");
            then(actionRoundRepository).shouldHaveNoInteractions();
            then(actionEventPublisher).shouldHaveNoInteractions();
            then(stateManager).shouldHaveNoInteractions();
        }

        @Test
        @DisplayName("computes timer duration from GameRulesPort")
        void start_usesGameRulesForTimerDuration() {
            // given
            given(gameRules.actionRoundTimerSeconds(PLAYER_IDS.size())).willReturn(TIMER_SECONDS);

            // when
            saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_IDS, PLAYER_IDS);

            // then
            then(gameRules).should(times(1)).actionRoundTimerSeconds(PLAYER_IDS.size());
        }

        @Test
        @DisplayName("A declaration leaves the card decision pending")
        void start_declaredPlayerStillSuppliesPlan() {
            var declared = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, true);
            declared.declare(ActivistDeclarationMode.RALLY, UUID.randomUUID(), UUID.randomUUID());
            given(gameRules.actionRoundTimerSeconds(1)).willReturn(TIMER_SECONDS);
            given(activistEraStateRepository.findDeclaredByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(declared));

            saga.start(GAME_ID, ERA_NUMBER, ROUND_NUMBER, List.of(PLAYER_1), List.of(PLAYER_1));

            var saved = ArgumentCaptor.forClass(ActionRound.class);
            then(actionRoundRepository).should().save(saved.capture());
            assertThat(saved.getValue().pendingPlayerIds()).containsExactly(PLAYER_1);
            assertThat(saved.getValue().submittedActions()).hasSize(1);
            then(stateManager).should(never()).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
        }
    }

    @Nested
    @DisplayName("handlePlayerSubmitted()")
    class HandlePlayerSubmittedTests {

        @Test
        @DisplayName("removes player from pending list — does not close when others remain")
        void handlePlayerSubmitted_removesPlayer_doesNotCloseWhenOthersRemain() {
            // given
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(PLAYER_2, PLAYER_3),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            then(stateManager).should(never()).markClosing(any(), any(int.class), any(int.class));
            then(actionRoundRepository)
                    .should(never())
                    .findByGameIdAndEraNumberAndRoundNumberWithLock(any(), any(int.class), any(int.class));
        }

        @Test
        @DisplayName("last player submits — triggers close via ALL_SUBMITTED")
        void handlePlayerSubmitted_lastPlayer_triggersClose() {
            // given
            var sagaId = UUID.randomUUID();
            var roundId = UUID.randomUUID();
            var updatedState = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));

            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            then(stateManager).should(times(1)).markClosing(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(actionRoundRepository)
                    .should(times(1))
                    .findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(stateManager).should(times(1)).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
        }

        @Test
        @DisplayName("missing saga returns empty — never treated as ALL_SUBMITTED")
        void handlePlayerSubmitted_missingSaga_doesNotClose() {
            // given
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.empty());

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            then(stateManager).should(never()).markClosing(any(), any(int.class), any(int.class));
            then(actionRoundRepository)
                    .should(never())
                    .findByGameIdAndEraNumberAndRoundNumberWithLock(any(), any(int.class), any(int.class));
        }
    }

    @Nested
    @DisplayName("handleTimerExpiry()")
    class HandleTimerExpiryTests {

        @Test
        @DisplayName("saga not found — silently returns")
        void handleTimerExpiry_sagaNotFound_returnsSilently() {
            // given
            var sagaId = UUID.randomUUID();
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.empty());

            // when
            saga.handleTimerExpiry(sagaId);

            // then
            then(stateManager).should(never()).markClosing(any(), any(int.class), any(int.class));
        }

        @Test
        @DisplayName("saga already COMPLETED — silently returns")
        void handleTimerExpiry_alreadyCompleted_returnsSilently() {
            // given
            var sagaId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.COMPLETED,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));

            // when
            saga.handleTimerExpiry(sagaId);

            // then
            then(stateManager).should(never()).markClosing(any(), any(int.class), any(int.class));
        }

        @Test
        @DisplayName("saga in WAITING state — triggers close via TIMER_EXPIRED")
        void handleTimerExpiry_waitingState_triggersClose() {
            // given
            var sagaId = UUID.randomUUID();
            var roundId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(PLAYER_2, PLAYER_3),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));

            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when
            saga.handleTimerExpiry(sagaId);

            // then
            then(stateManager).should(times(1)).markClosing(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(actionRoundRepository)
                    .should(times(1))
                    .findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(stateManager).should(times(1)).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
        }
    }

    @Nested
    @DisplayName("tryClose() — close outcomes")
    class TryCloseTests {

        @Test
        @DisplayName("AlreadyClosing outcome — completes saga without publishing events")
        void tryClose_alreadyClosing_completesSaga() {
            // given
            var roundId = UUID.randomUUID();
            var round = ActionRound.reconstitute(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    new ActionRound.PersistedState(
                            RoundStatus.CLOSING, "TIMER_EXPIRED", List.of(), List.of(), List.of(), List.of()));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // markSubmitted must return a state with empty pending to trigger tryClose
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            then(stateManager).should(times(1)).markClosing(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(stateManager).should(times(1)).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(actionEventPublisher).should(never()).publish(any());
            then(actionEventPublisher).should(never()).publishInternally(any());
        }

        @Test
        @DisplayName("Closed outcome with TIMER_EXPIRED — publishes ActionRoundTimerExpired and RoundSummaryPublished")
        void tryClose_timerExpired_publishesTimerExpiredAndRoundSummary() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when — simulate timer expiry path by calling handleTimerExpiry
            var sagaId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(PLAYER_2, PLAYER_3),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));
            saga.handleTimerExpiry(sagaId);

            // then
            then(actionEventPublisher).should(times(1)).publish(envelopeWithPayload(ActionRoundTimerExpired.class));
            then(actionRoundRepository).should(times(1)).save(any(ActionRound.class));
            then(actionEventPublisher).should(times(1)).publishRoundClosed(any());
            then(actionEventPublisher).should(times(1)).publish(envelopeWithPayload(RoundSummaryPublished.class));
            then(stateManager).should(times(1)).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
        }

        @Test
        @DisplayName("Closed outcome with ALL_SUBMITTED — does not publish ActionRoundTimerExpired")
        void tryClose_allSubmitted_doesNotPublishTimerExpired() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when — simulate all-submitted path
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(ActionRoundTimerExpired.class));
            then(actionRoundRepository).should(times(1)).save(any(ActionRound.class));
            then(actionEventPublisher).should(times(1)).publishRoundClosed(any());
            then(actionEventPublisher).should(times(1)).publish(envelopeWithPayload(RoundSummaryPublished.class));
        }

        @ParameterizedTest
        @ValueSource(strings = {"sealed", "corrupted", "redirected", "carried"})
        void roundTwoClose_publishesOnlySummary(String scenario) {
            var era = scenario.equals("carried") ? 2 : ERA_NUMBER;
            var eventId = UUID.randomUUID();
            var outcomeId = UUID.randomUUID();
            var first = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, era, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    first,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.PUSH, CardGrade.III, eventId, null, outcomeId, null));
            if (scenario.equals("corrupted")) {
                RoundPlans.accept(
                        first,
                        new SubmittedAction.SpecialActionSubmission(
                                PLAYER_2, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null, null, PLAYER_1));
            } else if (scenario.equals("sealed")) {
                RoundPlans.accept(
                        first,
                        new SubmittedAction.SpecialActionSubmission(
                                PLAYER_2, Faction.PROPHETS, SpecialAction.SEAL, null, null, eventId, outcomeId, null));
            } else if (scenario.equals("redirected")) {
                RoundPlans.accept(
                        first,
                        new SubmittedAction.CardAction(
                                PLAYER_2,
                                UUID.randomUUID(),
                                CardType.REDIRECT,
                                CardGrade.I,
                                null,
                                null,
                                null,
                                PLAYER_1));
            }
            lenient()
                    .when(futureEventDefinitionPort.findByGameIdAndEraNumber(GAME_ID, era))
                    .thenReturn(List.of(new FutureEventDefinitionPort.EventDefinition(
                            eventId,
                            List.of(
                                    new FutureEventDefinitionPort.OutcomeDefinition(outcomeId, 33),
                                    new FutureEventDefinitionPort.OutcomeDefinition(UUID.randomUUID(), 33),
                                    new FutureEventDefinitionPort.OutcomeDefinition(UUID.randomUUID(), 34)))));
            var second = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, era, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, era, 2))
                    .willReturn(Optional.of(second));
            lenient()
                    .when(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, era, 1))
                    .thenReturn(Optional.of(first));
            var waiting = new ActionRoundSagaState(
                    UUID.randomUUID(), GAME_ID, era, 2, ActionRoundSagaStatus.WAITING, List.of(), TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, era, 2, PLAYER_1)).willReturn(Optional.of(waiting));

            saga.handlePlayerSubmitted(GAME_ID, era, 2, PLAYER_1);

            var published = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(times(2)).publish(published.capture());
            assertThat(published.getAllValues())
                    .extracting(envelope -> envelope.payload().getClass().getSimpleName())
                    .containsExactly("ActionRoundStarted", "RoundSummaryPublished");
            then(actionEventPublisher).should().publishRoundClosed(any());
            then(actionEventPublisher).should().publishFrozenRound(any());
            then(actionEventPublisher).should().publishInternally(any(ActionRoundStarted.class));
            then(actionEventPublisher).shouldHaveNoMoreInteractions();
            then(futureEventDefinitionPort).shouldHaveNoInteractions();
        }
    }

    @Nested
    @DisplayName("EraActionFactsFinalized — final round bundle")
    class EraActionFactsFinalizedTests {

        @Test
        @DisplayName("Round 3 with a Foresight submission — bundles a ForesightFact")
        void tryClose_round3WithForesight_bundlesForesightFact() {
            // given
            var roundId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.PROPHETS,
                            SpecialAction.FORESIGHT,
                            null,
                            null,
                            targetEventId,
                            targetOutcomeId,
                            null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            var event = captor.getValue();
            assertThat(event.gameId()).isEqualTo(GAME_ID);
            assertThat(event.eraNumber()).isEqualTo(ERA_NUMBER);
            assertThat(event.foresightFacts())
                    .containsExactly(
                            new EraActionFactsFinalized.ForesightFact(3, targetEventId, targetOutcomeId, PLAYER_1));
        }

        @Test
        @DisplayName("Foresights from different rounds — each ForesightFact carries its own write round")
        void tryClose_foresightsAcrossRounds_bundleEachWithItsRound() {
            // given
            var firstEventId = UUID.randomUUID();
            var firstOutcomeId = UUID.randomUUID();
            var secondEventId = UUID.randomUUID();
            var secondOutcomeId = UUID.randomUUID();
            var round1 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.PROPHETS,
                            SpecialAction.FORESIGHT,
                            null,
                            null,
                            firstEventId,
                            firstOutcomeId,
                            null));
            var round3 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round3,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.PROPHETS,
                            SpecialAction.FORESIGHT,
                            null,
                            null,
                            secondEventId,
                            secondOutcomeId,
                            null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(round1));
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().foresightFacts())
                    .containsExactly(
                            new EraActionFactsFinalized.ForesightFact(1, firstEventId, firstOutcomeId, PLAYER_1),
                            new EraActionFactsFinalized.ForesightFact(3, secondEventId, secondOutcomeId, PLAYER_1));
        }

        @Test
        @DisplayName("Round 3 with a Fulfillment submission — bundles a FulfillmentFact")
        void tryClose_round3WithFulfillment_bundlesFulfillmentFact() {
            // given
            var roundId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.PROPHETS,
                            SpecialAction.FULFILLMENT,
                            null,
                            null,
                            targetEventId,
                            null,
                            null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            var event = captor.getValue();
            assertThat(event.fulfillmentFacts())
                    .containsExactly(new EraActionFactsFinalized.FulfillmentFact(PLAYER_1, targetEventId));
        }

        @Test
        @DisplayName("Round 3 — locks the first Rewrite, ignores a later one, and retains every Mimic from the era")
        void tryClose_round3_collectsRevisionistFactsAcrossTheEra() {
            var firstRewriteEventId = UUID.randomUUID();
            var firstRewriteOutcomeId = UUID.randomUUID();
            var latestRewriteEventId = UUID.randomUUID();
            var latestRewriteOutcomeId = UUID.randomUUID();
            var mimicEventId = UUID.randomUUID();
            var mimicOutcomeId = UUID.randomUUID();
            var round1 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.REVISIONISTS,
                            SpecialAction.REWRITE,
                            null,
                            null,
                            firstRewriteEventId,
                            firstRewriteOutcomeId,
                            null));
            var round2 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round2,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.REVISIONISTS,
                            SpecialAction.REWRITE,
                            null,
                            null,
                            latestRewriteEventId,
                            latestRewriteOutcomeId,
                            null));
            var round3 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round3,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.REVISIONISTS,
                            SpecialAction.MIMIC,
                            null,
                            null,
                            mimicEventId,
                            mimicOutcomeId,
                            null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(round1));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round2));
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().revisionistFacts())
                    .containsExactly(
                            new EraActionFactsFinalized.RevisionistFact(
                                    PLAYER_1, SpecialAction.REWRITE, firstRewriteEventId, firstRewriteOutcomeId),
                            new EraActionFactsFinalized.RevisionistFact(
                                    PLAYER_1, SpecialAction.MIMIC, mimicEventId, mimicOutcomeId));
        }

        @Test
        @DisplayName("Round 3 — a Rewrite cancelled by Nullify leaves no preference and a later Rewrite is ignored")
        void tryClose_round3_cancelledFirstRewriteLeavesNoPreference() {
            var nullifierId = UUID.randomUUID();
            // Both Rewrites name the same target, so they are equal by value and only their round tells them apart.
            var sameEventId = UUID.randomUUID();
            var sameOutcomeId = UUID.randomUUID();
            var round1 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, nullifierId));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.REVISIONISTS,
                            SpecialAction.REWRITE,
                            null,
                            null,
                            sameEventId,
                            sameOutcomeId,
                            null));
            RoundPlans.accept(round1, nullify(nullifierId, PLAYER_1));
            var round2 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    round2,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.REVISIONISTS,
                            SpecialAction.REWRITE,
                            null,
                            null,
                            sameEventId,
                            sameOutcomeId,
                            null));
            var round3 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(round1));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round2));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().revisionistFacts()).isEmpty();
        }

        @Test
        @DisplayName("NULLIFY removes every cancelled special from the era scoring bundle")
        void tryClose_nullifiedSpecials_doNotProduceEraScoringFacts() {
            var foresightPlayerId = UUID.randomUUID();
            var annihilatePlayerId = UUID.randomUUID();
            var rewritePlayerId = UUID.randomUUID();
            var fulfillmentPlayerId = UUID.randomUUID();
            var mimicPlayerId = UUID.randomUUID();

            var round1 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(foresightPlayerId, annihilatePlayerId, UUID.randomUUID(), UUID.randomUUID()));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.SpecialActionSubmission(
                            foresightPlayerId,
                            Faction.PROPHETS,
                            SpecialAction.FORESIGHT,
                            null,
                            null,
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            null));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.SpecialActionSubmission(
                            annihilatePlayerId,
                            Faction.ERASERS,
                            SpecialAction.ANNIHILATE,
                            null,
                            null,
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            null));
            var firstNullifierId = round1.pendingPlayerIds().getFirst();
            var secondNullifierId = round1.pendingPlayerIds().getLast();
            RoundPlans.accept(round1, nullify(firstNullifierId, foresightPlayerId));
            RoundPlans.accept(round1, nullify(secondNullifierId, annihilatePlayerId));

            var rewriteNullifierId = UUID.randomUUID();
            var round2 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(rewritePlayerId, rewriteNullifierId));
            RoundPlans.accept(
                    round2,
                    new SubmittedAction.SpecialActionSubmission(
                            rewritePlayerId,
                            Faction.REVISIONISTS,
                            SpecialAction.REWRITE,
                            null,
                            null,
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            null));
            RoundPlans.accept(round2, nullify(rewriteNullifierId, rewritePlayerId));

            var fulfillmentNullifierId = UUID.randomUUID();
            var mimicNullifierId = UUID.randomUUID();
            var round3 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(fulfillmentPlayerId, mimicPlayerId, fulfillmentNullifierId, mimicNullifierId));
            RoundPlans.accept(
                    round3,
                    new SubmittedAction.SpecialActionSubmission(
                            fulfillmentPlayerId,
                            Faction.PROPHETS,
                            SpecialAction.FULFILLMENT,
                            null,
                            null,
                            UUID.randomUUID(),
                            null,
                            null));
            RoundPlans.accept(
                    round3,
                    new SubmittedAction.SpecialActionSubmission(
                            mimicPlayerId,
                            Faction.REVISIONISTS,
                            SpecialAction.MIMIC,
                            null,
                            null,
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            null));
            RoundPlans.accept(round3, nullify(fulfillmentNullifierId, fulfillmentPlayerId));
            RoundPlans.accept(round3, nullify(mimicNullifierId, mimicPlayerId));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(round1));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round2));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().foresightFacts()).isEmpty();
            assertThat(captor.getValue().revisionistFacts()).isEmpty();
            assertThat(captor.getValue().fulfillmentFacts()).isEmpty();
        }

        @Test
        @DisplayName("Round 3 with no special actions — still publishes with empty fact lists")
        void tryClose_round3WithNoSpecials_publishesEmptyBundle() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            assertThat(captor.getValue().foresightFacts()).isEmpty();
        }

        @Test
        @DisplayName("Round 3 — re-bundles the persisted Activist declaration for idempotent scoring projection")
        void tryClose_round3_rebundlesActivistDeclaration() {
            // given
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var declaration = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            declaration.declare(ActivistDeclarationMode.RALLY, targetEventId, targetOutcomeId);
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            given(activistEraStateRepository.findDeclaredByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(declaration));
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            assertThat(captor.getValue().activistDeclarationFacts())
                    .containsExactly(new EraActionFactsFinalized.ActivistDeclarationFact(
                            PLAYER_1, SpecialAction.RALLY, targetEventId, targetOutcomeId));
        }

        @Test
        @DisplayName("Round 3 — omits an Activist declaration cancelled in Round 1")
        void tryClose_round3OmitsNullifiedActivistDeclaration() {
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var declarationAction = new SubmittedAction.SpecialActionSubmission(
                    PLAYER_1, Faction.ACTIVISTS, SpecialAction.RALLY, null, null, targetEventId, targetOutcomeId, null);
            var roundOne = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    new ActionRoundParticipants(List.of(PLAYER_1, PLAYER_2), List.of(declarationAction)));
            RoundPlans.accept(roundOne, nullify(PLAYER_2, PLAYER_1));
            var roundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            var declaration = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            declaration.declare(ActivistDeclarationMode.RALLY, targetEventId, targetOutcomeId);
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(roundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(roundOne));
            given(activistEraStateRepository.findDeclaredByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(declaration));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            assertThat(captor.getValue().activistDeclarationFacts()).isEmpty();
        }

        @Test
        @DisplayName("Round 3 — re-bundles a Momentum declaration for idempotent scoring projection")
        void tryClose_round3_rebundlesMomentumDeclaration() {
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var declaration = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, true);
            declaration.declare(ActivistDeclarationMode.MOMENTUM, targetEventId, targetOutcomeId);
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            given(activistEraStateRepository.findDeclaredByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(declaration));
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            assertThat(captor.getValue().activistDeclarationFacts())
                    .containsExactly(new EraActionFactsFinalized.ActivistDeclarationFact(
                            PLAYER_1, SpecialAction.MOMENTUM, targetEventId, targetOutcomeId));
        }

        @Test
        @DisplayName("Round 3 — omits a Momentum declaration cancelled in Round 1")
        void tryClose_round3OmitsNullifiedMomentumDeclaration() {
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var declarationAction = new SubmittedAction.SpecialActionSubmission(
                    PLAYER_1,
                    Faction.ACTIVISTS,
                    SpecialAction.MOMENTUM,
                    null,
                    null,
                    targetEventId,
                    targetOutcomeId,
                    null);
            var roundOne = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    new ActionRoundParticipants(List.of(PLAYER_1, PLAYER_2), List.of(declarationAction)));
            RoundPlans.accept(roundOne, nullify(PLAYER_2, PLAYER_1));
            var roundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            var declaration = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, true);
            declaration.declare(ActivistDeclarationMode.MOMENTUM, targetEventId, targetOutcomeId);
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(roundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(roundOne));
            given(activistEraStateRepository.findDeclaredByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(declaration));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            assertThat(captor.getValue().activistDeclarationFacts()).isEmpty();
        }

        @Test
        @DisplayName("Round 1 and 2 — never publish EraActionFactsFinalized")
        void tryClose_nonFinalRounds_neverPublishesBundle() {
            // given — round 1
            var round1Id = UUID.randomUUID();
            var round1 = new ActionRound(
                    round1Id,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(round1));
            var updatedState1 = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    1,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1)).willReturn(Optional.of(updatedState1));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1);

            // given — round 2
            var round2Id = UUID.randomUUID();
            var round2 = new ActionRound(
                    round2Id,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round2));
            var updatedState2 = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    2,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1)).willReturn(Optional.of(updatedState2));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1);

            // then
            then(actionEventPublisher).should(never()).publishInternally(any(EraActionFactsFinalized.class));
        }
    }

    @Nested
    @DisplayName("ExposeBehaviorChanged — public observation at final round close")
    class ExposeBehaviorChangedPublishTests {

        @Test
        @DisplayName("exposed player's Round 3 signature differs from Round 1 — publishes a filtered Kafka event")
        void tryClose_round3SignatureDiffers_publishesExposeBehaviorChanged() {
            // given — Round 1 exposed PLAYER_2 with a Push signature on (targetEventId, targetOutcomeId)
            var stateId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var roundOneSignature =
                    new ProbabilityInfluenceSignature(CardType.PUSH, targetEventId, null, targetOutcomeId);
            var activistState = new ActivistEraState(stateId, GAME_ID, ERA_NUMBER, PLAYER_1, false);
            activistState.expose(PLAYER_2, roundOneSignature);
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(activistState));

            // Round 3 — PLAYER_2 responds with a Suppress card on the same event/outcome, a qualifying change
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.SUPPRESS, targetEventId, null, targetOutcomeId));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2);

            var envelopeCaptor = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(envelopeCaptor.capture());
            var exposeEnvelope = envelopeCaptor.getAllValues().stream()
                    .filter(e -> e.payload() instanceof ExposeBehaviorChanged)
                    .findFirst()
                    .orElseThrow();
            assertThat(exposeEnvelope.payload())
                    .isEqualTo(new ExposeBehaviorChanged(GAME_ID, ERA_NUMBER, 3, PLAYER_1, PLAYER_2));
            assertThat(publishedExposeFacts())
                    .containsExactly(new EraActionFactsFinalized.ExposeFact(PLAYER_1, PLAYER_2, targetEventId));

            then(activistEraStateRepository).should().save(activistState);
        }

        @Test
        @DisplayName("exposed player's Round 3 signature matches Round 1 — no behavior notification")
        void tryClose_round3SignatureUnchanged_doesNotPublish() {
            // given — Round 1 exposed PLAYER_2 with a Push signature on (targetEventId, targetOutcomeId)
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var roundOneSignature =
                    new ProbabilityInfluenceSignature(CardType.PUSH, targetEventId, null, targetOutcomeId);
            var activistState = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            activistState.expose(PLAYER_2, roundOneSignature);
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(activistState));

            // Round 3 — PLAYER_2 plays the identical signature again (not a qualifying change)
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.PUSH, targetEventId, null, targetOutcomeId));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2);

            // then
            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(ExposeBehaviorChanged.class));
            assertThat(publishedExposeFacts())
                    .containsExactly(new EraActionFactsFinalized.ExposeFact(PLAYER_1, PLAYER_2, targetEventId));
        }

        @Test
        void tryClose_round3NonShiftStillScoresTheEarlierReveal() {
            var targetEventId = UUID.randomUUID();
            var activistState = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            activistState.expose(
                    PLAYER_2, new ProbabilityInfluenceSignature(CardType.PUSH, targetEventId, null, UUID.randomUUID()));
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(activistState));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.STALL, UUID.randomUUID(), null, UUID.randomUUID()));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2);

            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(ExposeBehaviorChanged.class));
            assertThat(publishedExposeFacts())
                    .containsExactly(new EraActionFactsFinalized.ExposeFact(PLAYER_1, PLAYER_2, targetEventId));
        }

        @Test
        void tryClose_round3SkipStillScoresTheEarlierReveal() {
            var targetEventId = UUID.randomUUID();
            var activistState = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            activistState.expose(
                    PLAYER_2, new ProbabilityInfluenceSignature(CardType.PUSH, targetEventId, null, UUID.randomUUID()));
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(activistState));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            var sagaId = UUID.randomUUID();
            given(stateManager.findBySagaId(sagaId))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            sagaId,
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(PLAYER_2),
                            TIMER_EXPIRES_AT)));

            saga.handleTimerExpiry(sagaId);

            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(ExposeBehaviorChanged.class));
            assertThat(publishedExposeFacts())
                    .containsExactly(new EraActionFactsFinalized.ExposeFact(PLAYER_1, PLAYER_2, targetEventId));
        }

        @Test
        void tryClose_cancelledExposeProducesNeitherScoreNorBehaviorNotification() {
            var activistState = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            activistState.expose(
                    PLAYER_2, new ProbabilityInfluenceSignature(CardType.PUSH, targetEventId, null, targetOutcomeId));
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(activistState));
            var roundTwo = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_3));
            RoundPlans.accept(
                    roundTwo,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.ACTIVISTS, SpecialAction.EXPOSE, null, null, null, null, PLAYER_2));
            RoundPlans.accept(roundTwo, nullify(PLAYER_3, PLAYER_1));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(roundTwo));
            var roundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    roundThree,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.SUPPRESS, targetEventId, null, targetOutcomeId));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(roundThree));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2);

            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(ExposeBehaviorChanged.class));
            assertThat(publishedExposeFacts()).isEmpty();
        }
    }

    @Nested
    @DisplayName("Corrupt correlation — bundled into the era's final round close")
    class CorruptCorrelationTests {

        @Test
        @DisplayName("Round 3 — target played a PUSH card this round — bundles a CorruptCorrelationFact")
        void tryClose_round3CorruptTargetPlayedPushCard_bundlesCorrelation() {
            // given
            var roundId = UUID.randomUUID();
            var cardInstanceId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_2, cardInstanceId, CardType.PUSH, targetEventId, null, targetOutcomeId));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null, null, PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should(times(1)).publishInternally(captor.capture());
            assertThat(captor.getValue().corruptCorrelationFacts())
                    .containsExactly(new EraActionFactsFinalized.CorruptCorrelationFact(
                            PLAYER_1, PLAYER_2, cardInstanceId, targetEventId, null, targetOutcomeId));
        }

        @Test
        @DisplayName("Round 1 Corrupt correlation is still bundled at Round 3 close")
        void tryClose_round1CorruptCorrelation_bundledAtRound3Close() {
            var cardInstanceId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();
            var round1 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.CardAction(
                            PLAYER_2, cardInstanceId, CardType.PUSH, targetEventId, null, targetOutcomeId));
            RoundPlans.accept(
                    round1,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null, null, PLAYER_2));
            var round3 = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(round1));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().corruptCorrelationFacts())
                    .containsExactly(new EraActionFactsFinalized.CorruptCorrelationFact(
                            PLAYER_1, PLAYER_2, cardInstanceId, targetEventId, null, targetOutcomeId));
        }

        @Test
        @DisplayName("target played no card this round — bundles no CorruptCorrelationFact")
        void tryClose_corruptTargetPlayedNoCard_bundlesNoCorrelation() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null, null, PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().corruptCorrelationFacts()).isEmpty();
        }

        @Test
        @DisplayName("target played a non-shift special this round — bundles no CorruptCorrelationFact")
        void tryClose_corruptTargetPlayedNonShiftSpecial_bundlesNoCorrelation() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_2,
                            Faction.PROPHETS,
                            SpecialAction.FORESIGHT,
                            null,
                            null,
                            UUID.randomUUID(),
                            UUID.randomUUID(),
                            null));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null, null, PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().corruptCorrelationFacts()).isEmpty();
        }

        @Test
        @DisplayName("no Corrupt submitted this round — bundles no CorruptCorrelationFact")
        void tryClose_noCorrupt_bundlesNoCorrelation() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.PUSH, UUID.randomUUID(), null, UUID.randomUUID()));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));

            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    3,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(Optional.of(updatedState));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<EraActionFactsFinalized>captor();
            then(actionEventPublisher).should().publishInternally(captor.capture());
            assertThat(captor.getValue().corruptCorrelationFacts()).isEmpty();
        }
    }

    @Nested
    @DisplayName("RoundSummaryPublished content")
    class RoundSummaryContentTests {

        @Test
        @DisplayName("includes card actions with correct category and family")
        void roundSummary_includesCardActions() {
            // given
            var roundId = UUID.randomUUID();
            var cardInstanceId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();

            // Build a round with one card action submitted
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1, cardInstanceId, CardType.PUSH, targetEventId, null, targetOutcomeId));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when — trigger close via all-submitted
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            var summaryEnvelope = captor.getAllValues().stream()
                    .filter(e -> e.payload() instanceof RoundSummaryPublished)
                    .findFirst()
                    .orElseThrow();
            var summary = (RoundSummaryPublished) summaryEnvelope.payload();
            // 1 card action + 2 skipped players (PLAYER_2, PLAYER_3 still pending when close() is called)
            assertThat(summary.actionSummaries()).hasSize(3);
            var cardSummary = summary.actionSummaries().stream()
                    .filter(s -> !s.skipped())
                    .findFirst()
                    .orElseThrow();
            assertThat(cardSummary).satisfies(s -> {
                assertThat(s.playerId()).isEqualTo(PLAYER_1);
                assertThat(s.actionCategory()).isEqualTo(CardCategory.PROBABILITY_SHIFTER);
                assertThat(s.actionFamily()).isEqualTo(ActionFamily.CARD);
                assertThat(s.skipped()).isFalse();
            });
        }

        @Test
        @DisplayName("a player-targeting card action exposes only category and family, never the target player")
        void roundSummary_playerTargetingCardActionDoesNotLeakTarget() {
            // given
            var roundId = UUID.randomUUID();
            var cardInstanceId = UUID.randomUUID();

            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1, cardInstanceId, CardType.JAM, CardGrade.I, null, null, null, PLAYER_2));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when — trigger close via all-submitted
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            var summaryEnvelope = captor.getAllValues().stream()
                    .filter(e -> e.payload() instanceof RoundSummaryPublished)
                    .findFirst()
                    .orElseThrow();
            var summary = (RoundSummaryPublished) summaryEnvelope.payload();
            var cardSummary = summary.actionSummaries().stream()
                    .filter(s -> !s.skipped())
                    .findFirst()
                    .orElseThrow();
            assertThat(cardSummary).satisfies(s -> {
                assertThat(s.playerId()).isEqualTo(PLAYER_1);
                assertThat(s.actionCategory()).isEqualTo(CardCategory.DISRUPTION);
                assertThat(s.actionFamily()).isEqualTo(ActionFamily.CARD);
                assertThat(s.skipped()).isFalse();
            });
        }

        @Test
        @DisplayName("includes special actions with correct category and family")
        void roundSummary_includesSpecialActions() {
            // given
            var roundId = UUID.randomUUID();
            var targetEventId = UUID.randomUUID();
            var targetOutcomeId = UUID.randomUUID();

            // Build a round with one special action submitted
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1,
                            Faction.ERASERS,
                            SpecialAction.ANNIHILATE,
                            null,
                            null,
                            targetEventId,
                            targetOutcomeId,
                            null));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            var summaryEnvelope = captor.getAllValues().stream()
                    .filter(e -> e.payload() instanceof RoundSummaryPublished)
                    .findFirst()
                    .orElseThrow();
            var summary = (RoundSummaryPublished) summaryEnvelope.payload();
            // 1 special action + 2 skipped players (PLAYER_2, PLAYER_3 still pending when close() is called)
            assertThat(summary.actionSummaries()).hasSize(3);
            var specialSummary = summary.actionSummaries().stream()
                    .filter(s -> !s.skipped())
                    .findFirst()
                    .orElseThrow();
            assertThat(specialSummary).satisfies(s -> {
                assertThat(s.playerId()).isEqualTo(PLAYER_1);
                assertThat(s.actionCategory()).isNull();
                assertThat(s.actionFamily()).isEqualTo(ActionFamily.SPECIAL);
                assertThat(s.skipped()).isFalse();
            });
        }

        @Test
        @DisplayName("a Decoy shows its declared disguise category, never its own")
        void roundSummary_decoyShowsDisguise() {
            // given
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1,
                            UUID.randomUUID(),
                            CardType.DECOY,
                            CardGrade.I,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            CardCategory.PROBABILITY_SHIFTER));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when
            var updatedState = new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(updatedState));
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            // then
            var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            var summary = captor.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(RoundSummaryPublished.class::isInstance)
                    .map(RoundSummaryPublished.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertThat(summary.actionSummaries())
                    .filteredOn(s -> !s.skipped())
                    .singleElement()
                    .satisfies(s -> {
                        assertThat(s.playerId()).isEqualTo(PLAYER_1);
                        assertThat(s.actionCategory()).isEqualTo(CardCategory.PROBABILITY_SHIFTER);
                        assertThat(s.actionFamily()).isEqualTo(ActionFamily.CARD);
                    });
        }

        @Test
        @DisplayName("includes skipped players with skipped=true")
        void roundSummary_includesSkippedPlayers() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when — timer expiry path with pending players
            var sagaId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(PLAYER_2, PLAYER_3),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));
            saga.handleTimerExpiry(sagaId);

            // then
            var captor = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            var summaryEnvelope = captor.getAllValues().stream()
                    .filter(e -> e.payload() instanceof RoundSummaryPublished)
                    .findFirst()
                    .orElseThrow();
            var summary = (RoundSummaryPublished) summaryEnvelope.payload();
            assertThat(summary.actionSummaries()).hasSize(2);
            assertThat(summary.actionSummaries()).allMatch(ActionSummary::skipped);
            assertThat(summary.actionSummaries()).allMatch(s -> s.actionCategory() == null && s.actionFamily() == null);
            assertThat(summary.actionSummaries())
                    .extracting(ActionSummary::playerId)
                    .containsExactlyInAnyOrder(PLAYER_2, PLAYER_3);
        }

        @Test
        @DisplayName("a pass is published exactly like a timeout skip — same skip events, timer fact and summary")
        void roundSummary_passIsIndistinguishableFromTimeoutSkip() {
            // given — two identical rounds; in one PLAYER_2 passed, in the other it simply timed out
            var passedRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            RoundPlans.pass(passedRound, PLAYER_2);
            passedRound.pullEvents();
            var timedOutRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            timedOutRound.pullEvents();

            // when
            var passedPayloads = externalPayloadsOfTimerClose(passedRound);
            Mockito.clearInvocations(actionEventPublisher);
            var timedOutPayloads = externalPayloadsOfTimerClose(timedOutRound);

            // then
            assertThat(passedPayloads)
                    .isNotEmpty()
                    .isEqualTo(timedOutPayloads)
                    .filteredOn(RoundSummaryPublished.class::isInstance)
                    .singleElement(type(RoundSummaryPublished.class))
                    .extracting(RoundSummaryPublished::actionSummaries, list(ActionSummary.class))
                    .containsExactlyInAnyOrder(
                            new ActionSummary(PLAYER_2, null, null, true),
                            new ActionSummary(PLAYER_3, null, null, true));
        }

        @Test
        @DisplayName("the last player's pass closes the round early and the passer appears as a neutral skip")
        void roundSummary_lastPassClosesRoundEarly() {
            // given — PLAYER_1 played a card, then PLAYER_2 passed as the last pending player
            var sagaId = UUID.randomUUID();
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.PUSH, UUID.randomUUID(), null, UUID.randomUUID()));
            RoundPlans.pass(round, PLAYER_2);
            round.pullEvents();
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            sagaId,
                            GAME_ID,
                            ERA_NUMBER,
                            ROUND_NUMBER,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            // when
            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_2);

            // then
            assertThat(round.status()).isEqualTo(RoundStatus.CLOSED);
            assertThat(round.closedReason()).isEqualTo("ALL_SUBMITTED");
            then(stateManager).should().complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
            then(timerRegistry).should().cancel(sagaId);
            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(ActionRoundTimerExpired.class));
            var captor = ArgumentCaptor.<DomainEventEnvelope<ActionEventPayload>>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            var summary = captor.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(RoundSummaryPublished.class::isInstance)
                    .map(RoundSummaryPublished.class::cast)
                    .findFirst()
                    .orElseThrow();
            assertThat(summary.actionSummaries())
                    .containsExactly(
                            new ActionSummary(PLAYER_1, CardType.PUSH.getCategory(), ActionFamily.CARD, false),
                            new ActionSummary(PLAYER_2, null, null, true));
            then(actionEventPublisher)
                    .should()
                    .publishRoundClosed(argThat(event -> event.payload().totalActions() == 1));
        }

        private List<Object> externalPayloadsOfTimerClose(ActionRound round) {
            var sagaId = UUID.randomUUID();
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));
            given(stateManager.findBySagaId(sagaId))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            sagaId,
                            GAME_ID,
                            ERA_NUMBER,
                            ROUND_NUMBER,
                            ActionRoundSagaStatus.WAITING,
                            round.pendingPlayerIds(),
                            TIMER_EXPIRES_AT)));
            saga.handleTimerExpiry(sagaId);
            var captor = ArgumentCaptor.<DomainEventEnvelope<ActionEventPayload>>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(captor.capture());
            return captor.getAllValues().stream()
                    .<Object>map(DomainEventEnvelope::payload)
                    .toList();
        }
    }

    @Nested
    @DisplayName("Jam suppression lifecycle")
    class JamSuppressionLifecycleTests {

        @Test
        @DisplayName("applies one Jam per distinct target after the public summary")
        void appliesOneJamPerDistinctTargetAfterPublicSummary() {
            var target = new PlayerState(UUID.randomUUID(), GAME_ID, PLAYER_2);
            var otherPlayer = new PlayerState(UUID.randomUUID(), GAME_ID, PLAYER_3);
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.JAM, CardGrade.I, null, null, null, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_3, UUID.randomUUID(), CardType.JAM, CardGrade.I, null, null, null, PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target, otherPlayer));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            ROUND_NUMBER,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            assertThat(target.isJammed()).isTrue();
            assertThat(otherPlayer.isJammed()).isFalse();
            then(playerStateRepository).should().save(target);
            var published = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(published.capture());
            var jammedEvents = published.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(PlayerJammed.class::isInstance)
                    .map(PlayerJammed.class::cast)
                    .toList();
            assertThat(jammedEvents).containsExactly(new PlayerJammed(GAME_ID, ERA_NUMBER, PLAYER_2, ROUND_NUMBER + 1));
            var roundSummaries = published.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(RoundSummaryPublished.class::isInstance)
                    .map(RoundSummaryPublished.class::cast)
                    .toList();
            assertThat(roundSummaries).singleElement();
            assertThat(Arrays.stream(ActionSummary.class.getRecordComponents())
                            .map(RecordComponent::getName)
                            .toList())
                    .containsExactly("playerId", "actionCategory", "actionFamily", "skipped");
            then(playerStateRepository).should().lockAllByGameId(GAME_ID);
            var ordered = inOrder(actionEventPublisher);
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(RoundSummaryPublished.class));
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(PlayerJammed.class));
        }

        @Test
        @DisplayName("a NULLIFY-cancelled Jam does not suppress its target")
        void nullifiedJamDoesNotSuppressTarget() {
            var target = new PlayerState(UUID.randomUUID(), GAME_ID, PLAYER_2);
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_3));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.JAM, CardGrade.I, null, null, null, PLAYER_2));
            RoundPlans.acceptCard(round, nullify(PLAYER_3, PLAYER_1), RoundPlan.Slot.CARD);
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            ROUND_NUMBER,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            assertThat(target.isJammed()).isFalse();
            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(PlayerJammed.class));
        }

        @Test
        @DisplayName("clears Jam when the suppressed round closes without a replacement")
        void clearsJamWhenSuppressedRoundClosesWithoutReplacement() {
            var target = PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    PLAYER_2,
                    Faction.ERASERS,
                    new PlayerState.PersistedState(List.of(), Set.of(), true, false));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            2,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_2);

            assertThat(target.isJammed()).isFalse();
            then(playerStateRepository).should().save(target);
            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(PlayerJammed.class));
        }

        @Test
        @DisplayName("replaces a consecutive Jam without stacking its duration")
        void replacesConsecutiveJamWithoutStackingItsDuration() {
            var target = PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    PLAYER_2,
                    Faction.ERASERS,
                    new PlayerState.PersistedState(List.of(), Set.of(), true, false));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.JAM, CardGrade.I, null, null, null, PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            2,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1);

            assertThat(target.isJammed()).isTrue();
            var published = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(published.capture());
            assertThat(published.getAllValues().stream().map(DomainEventEnvelope::payload))
                    .contains(new PlayerJammed(GAME_ID, ERA_NUMBER, PLAYER_2, 3));
        }

        @Test
        @DisplayName("clears every Jam at the final round boundary")
        void clearsEveryJamAtFinalRoundBoundary() {
            var target = PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    PLAYER_2,
                    Faction.ERASERS,
                    new PlayerState.PersistedState(List.of(), Set.of(), true, false));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2);

            assertThat(target.isJammed()).isFalse();
            then(playerStateRepository).should().save(target);
            then(actionEventPublisher).should(never()).publish(envelopeWithPayload(PlayerJammed.class));
        }
    }

    @Nested
    @DisplayName("Obscure one-round lifecycle")
    class ObscureLifecycleTests {

        @Test
        @DisplayName("applies Obscure for the following round after close")
        void appliesObscureForFollowingRound() {
            var obscured = new PlayerState(UUID.randomUUID(), GAME_ID, PLAYER_1);
            var other = new PlayerState(UUID.randomUUID(), GAME_ID, PLAYER_2);
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.REVISIONISTS, SpecialAction.OBSCURE, null, null, null, null, null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(obscured, other));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            ROUND_NUMBER,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, ROUND_NUMBER, PLAYER_1);

            assertThat(obscured.isObscured()).isTrue();
            assertThat(other.isObscured()).isFalse();
            then(playerStateRepository).should().save(obscured);
        }

        @Test
        @DisplayName("clears Obscure when the obscured round closes without replacement")
        void clearsObscureWhenObscuredRoundClosesWithoutReplacement() {
            var target = PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    PLAYER_2,
                    Faction.REVISIONISTS,
                    new PlayerState.PersistedState(List.of(), Set.of(), false, true));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            2,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_2);

            assertThat(target.isObscured()).isFalse();
            then(playerStateRepository).should().save(target);
        }

        @Test
        @DisplayName("clears a carried Obscure at the final round boundary and never crosses the era")
        void clearsEveryObscureAtFinalRoundBoundary() {
            var target = PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    PLAYER_2,
                    Faction.REVISIONISTS,
                    new PlayerState.PersistedState(List.of(), Set.of(), false, true));
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(round));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2))
                    .willReturn(Optional.of(new ActionRoundSagaState(
                            UUID.randomUUID(),
                            GAME_ID,
                            ERA_NUMBER,
                            3,
                            ActionRoundSagaStatus.WAITING,
                            List.of(),
                            TIMER_EXPIRES_AT)));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_2);

            assertThat(target.isObscured()).isFalse();
        }
    }

    @Nested
    @DisplayName("Trace influence resolution")
    class TraceInfluenceResolutionTests {

        @Test
        @DisplayName("publishes direct influencers after the round summary")
        void publishesDirectInfluencersAfterRoundSummary() {
            var targetEventId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.PUSH, targetEventId, null, UUID.randomUUID()));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_3, UUID.randomUUID(), CardType.SUPPRESS, targetEventId, null, UUID.randomUUID()));
            var currentRound = traceRound(ERA_NUMBER, 2, PLAYER_1, CardGrade.I, targetEventId);

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(currentRound));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(previousRound));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1)).willReturn(completedState(2));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1);

            var traced = tracedEvents();
            assertThat(traced)
                    .containsExactly(new InfluenceTraced(
                            GAME_ID, ERA_NUMBER, 2, PLAYER_1, targetEventId, List.of(PLAYER_2, PLAYER_3), List.of()));
            var ordered = inOrder(actionEventPublisher);
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(RoundSummaryPublished.class));
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(InfluenceTraced.class));
        }

        @Test
        @DisplayName("excludes DECOY and returns an empty result for an absent predecessor event")
        void excludesDecoyAndReturnsEmptyResultForAbsentEvent() {
            var tracedEventId = UUID.randomUUID();
            var absentTargetId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2,
                            UUID.randomUUID(),
                            CardType.DECOY,
                            CardGrade.I,
                            null,
                            null,
                            null,
                            null,
                            null,
                            null,
                            CardCategory.PROBABILITY_SHIFTER));
            var currentRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    currentRound,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.TRACE, CardGrade.I, tracedEventId, null, null, null));
            RoundPlans.accept(
                    currentRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2,
                            UUID.randomUUID(),
                            CardType.TRACE,
                            CardGrade.I,
                            absentTargetId,
                            null,
                            null,
                            null));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(currentRound));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(previousRound));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1)).willReturn(completedState(2));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1);

            assertThat(tracedEvents())
                    .containsExactlyInAnyOrder(
                            new InfluenceTraced(GAME_ID, ERA_NUMBER, 2, PLAYER_1, tracedEventId, List.of(), List.of()),
                            new InfluenceTraced(
                                    GAME_ID, ERA_NUMBER, 2, PLAYER_2, absentTargetId, List.of(), List.of()));
        }

        @Test
        @DisplayName("reads the preceding era's final round for Era 2 Round 1")
        void crossesTheEraBoundary() {
            var targetEventId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, 1, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2,
                            UUID.randomUUID(),
                            CardType.SWING,
                            targetEventId,
                            UUID.randomUUID(),
                            UUID.randomUUID()));
            var currentRound = traceRound(2, 1, PLAYER_1, CardGrade.I, targetEventId);

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, 2, 1))
                    .willReturn(Optional.of(currentRound));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 1, 3))
                    .willReturn(Optional.of(previousRound));
            given(stateManager.markSubmitted(GAME_ID, 2, 1, PLAYER_1)).willReturn(completedState(1));

            saga.handlePlayerSubmitted(GAME_ID, 2, 1, PLAYER_1);

            assertThat(tracedEvents())
                    .containsExactly(
                            new InfluenceTraced(GAME_ID, 2, 1, PLAYER_1, targetEventId, List.of(PLAYER_2), List.of()));
        }

        @Test
        @DisplayName("Grade II publishes one result for every predecessor-era event")
        void gradeTwoPublishesEveryPredecessorEraEvent() {
            var firstEventId = UUID.randomUUID();
            var secondEventId = UUID.randomUUID();
            var untouchedEventId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.PUSH, firstEventId, null, UUID.randomUUID()));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_3, UUID.randomUUID(), CardType.SUPPRESS, secondEventId, null, UUID.randomUUID()));
            var currentRound = traceRound(ERA_NUMBER, 2, PLAYER_1, CardGrade.II, firstEventId);
            var definitions = List.of(
                    new FutureEventDefinitionPort.EventDefinition(firstEventId, List.of()),
                    new FutureEventDefinitionPort.EventDefinition(secondEventId, List.of()),
                    new FutureEventDefinitionPort.EventDefinition(untouchedEventId, List.of()));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(currentRound));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(previousRound));
            given(futureEventDefinitionPort.findByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(definitions);
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1)).willReturn(completedState(2));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1);

            assertThat(tracedEvents())
                    .containsExactly(
                            new InfluenceTraced(
                                    GAME_ID, ERA_NUMBER, 2, PLAYER_1, firstEventId, List.of(PLAYER_2), List.of()),
                            new InfluenceTraced(
                                    GAME_ID, ERA_NUMBER, 2, PLAYER_1, secondEventId, List.of(PLAYER_3), List.of()),
                            new InfluenceTraced(
                                    GAME_ID, ERA_NUMBER, 2, PLAYER_1, untouchedEventId, List.of(), List.of()));
        }

        @Test
        @DisplayName("reports a Mimic on the traced event as a Mimic influence, ignoring other specials and events")
        void reportsMimicInfluence() {
            var targetEventId = UUID.randomUUID();
            var eraserId = UUID.randomUUID();
            var otherMimicId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3, eraserId, otherMimicId));
            RoundPlans.accept(
                    previousRound, special(PLAYER_2, Faction.REVISIONISTS, SpecialAction.MIMIC, targetEventId));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_3, UUID.randomUUID(), CardType.PUSH, targetEventId, null, UUID.randomUUID()));
            RoundPlans.accept(
                    previousRound, special(eraserId, Faction.ERASERS, SpecialAction.ANNIHILATE, targetEventId));
            RoundPlans.accept(
                    previousRound, special(otherMimicId, Faction.REVISIONISTS, SpecialAction.MIMIC, UUID.randomUUID()));

            closeTraceRoundTwo(targetEventId, previousRound);

            assertThat(tracedEvents())
                    .containsExactly(new InfluenceTraced(
                            GAME_ID,
                            ERA_NUMBER,
                            2,
                            PLAYER_1,
                            targetEventId,
                            List.of(PLAYER_2, PLAYER_3),
                            List.of(PLAYER_2)));
        }

        @Test
        @DisplayName("reports no Mimic influencer when only shift cards influenced the traced event")
        void cardOnlyInfluenceReportsNoMimic() {
            var targetEventId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    previousRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.PUSH, targetEventId, null, UUID.randomUUID()));

            closeTraceRoundTwo(targetEventId, previousRound);

            assertThat(tracedEvents())
                    .containsExactly(new InfluenceTraced(
                            GAME_ID, ERA_NUMBER, 2, PLAYER_1, targetEventId, List.of(PLAYER_2), List.of()));
        }

        @Test
        @DisplayName("omits a Mimic whose player a Nullify cancelled")
        void omitsCancelledMimic() {
            var targetEventId = UUID.randomUUID();
            var previousRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    previousRound, special(PLAYER_2, Faction.REVISIONISTS, SpecialAction.MIMIC, targetEventId));
            RoundPlans.accept(previousRound, nullify(PLAYER_3, PLAYER_2));

            closeTraceRoundTwo(targetEventId, previousRound);

            assertThat(tracedEvents())
                    .containsExactly(
                            new InfluenceTraced(GAME_ID, ERA_NUMBER, 2, PLAYER_1, targetEventId, List.of(), List.of()));
        }

        private void closeTraceRoundTwo(UUID targetEventId, ActionRound previousRound) {
            var currentRound = traceRound(ERA_NUMBER, 2, PLAYER_1, CardGrade.I, targetEventId);
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(currentRound));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(previousRound));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1)).willReturn(completedState(2));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, PLAYER_1);
        }

        private SubmittedAction.SpecialActionSubmission special(
                UUID playerId, Faction faction, SpecialAction specialAction, UUID targetEventId) {
            return new SubmittedAction.SpecialActionSubmission(
                    playerId, faction, specialAction, null, null, targetEventId, UUID.randomUUID(), null);
        }

        private ActionRound traceRound(
                int eraNumber, int roundNumber, UUID playerId, CardGrade grade, UUID targetEventId) {
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, eraNumber, roundNumber, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(playerId));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            playerId, UUID.randomUUID(), CardType.TRACE, grade, targetEventId, null, null, null));
            return round;
        }

        private Optional<ActionRoundSagaState> completedState(int roundNumber) {
            return Optional.of(new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    roundNumber,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT));
        }

        private List<InfluenceTraced> tracedEvents() {
            var published = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(published.capture());
            return published.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(InfluenceTraced.class::isInstance)
                    .map(InfluenceTraced.class::cast)
                    .toList();
        }
    }

    @Nested
    @DisplayName("Intercept hand resolution")
    class InterceptHandResolutionTests {

        @Test
        @DisplayName("grade I publishes one sampled card to the intercepting viewer after the round summary")
        void gradeOnePublishesSampledCardAfterRoundSummary() {
            var targetCard = new PlayerState.CardInstance(UUID.randomUUID(), CardType.SWING, CardGrade.III);
            var currentRound = interceptRound(ERA_NUMBER, 1, PLAYER_1, CardGrade.I, PLAYER_2);

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(currentRound));
            given(playerStateRepository.findAllByGameId(GAME_ID))
                    .willReturn(List.of(playerState(PLAYER_1, List.of()), playerState(PLAYER_2, List.of(targetCard))));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1)).willReturn(waitingState(1));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1);

            assertThat(interceptedEvents())
                    .containsExactly(new HandCardIntercepted(
                            GAME_ID,
                            ERA_NUMBER,
                            1,
                            PLAYER_1,
                            PLAYER_2,
                            List.of(new HandCardIntercepted.RevealedCard(
                                    targetCard.cardInstanceId(), targetCard.cardType(), targetCard.grade()))));
            var ordered = inOrder(actionEventPublisher);
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(RoundSummaryPublished.class));
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(HandCardIntercepted.class));
        }

        @Test
        @DisplayName("grade II reveals two distinct cards genuinely in the target hand")
        void gradeTwoRevealsTwoDistinctCards() {
            var first = new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I);
            var second = new PlayerState.CardInstance(UUID.randomUUID(), CardType.SCAN, CardGrade.II);
            var third = new PlayerState.CardInstance(UUID.randomUUID(), CardType.JAM, CardGrade.I);
            var hand = List.of(first, second, third);
            var currentRound = interceptRound(ERA_NUMBER, 1, PLAYER_1, CardGrade.II, PLAYER_2);

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(currentRound));
            given(playerStateRepository.findAllByGameId(GAME_ID))
                    .willReturn(List.of(playerState(PLAYER_1, List.of()), playerState(PLAYER_2, hand)));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1)).willReturn(waitingState(1));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1);

            var revealed = interceptedEvents();
            assertThat(revealed).hasSize(1);
            assertThat(revealed.getFirst().playerId()).isEqualTo(PLAYER_1);
            assertThat(revealed.getFirst().targetPlayerId()).isEqualTo(PLAYER_2);
            assertThat(revealed.getFirst().revealedCards()).hasSize(2).doesNotHaveDuplicates();
            assertThat(hand.stream()
                            .map(card -> new HandCardIntercepted.RevealedCard(
                                    card.cardInstanceId(), card.cardType(), card.grade()))
                            .toList())
                    .containsAll(revealed.getFirst().revealedCards());
        }

        @Test
        @DisplayName("empty target hand yields a reveal with no cards, not a failure")
        void emptyTargetHandYieldsEmptyReveal() {
            var currentRound = interceptRound(ERA_NUMBER, 1, PLAYER_1, CardGrade.I, PLAYER_2);

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(currentRound));
            given(playerStateRepository.findAllByGameId(GAME_ID))
                    .willReturn(List.of(playerState(PLAYER_1, List.of()), playerState(PLAYER_2, List.of())));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1)).willReturn(waitingState(1));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1);

            assertThat(interceptedEvents())
                    .containsExactly(new HandCardIntercepted(GAME_ID, ERA_NUMBER, 1, PLAYER_1, PLAYER_2, List.of()));
        }

        @Test
        @DisplayName("missing target state is treated as an empty hand")
        void missingTargetStateYieldsEmptyReveal() {
            var currentRound = interceptRound(ERA_NUMBER, 1, PLAYER_1, CardGrade.II, PLAYER_2);

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(currentRound));
            given(playerStateRepository.findAllByGameId(GAME_ID)).willReturn(List.of(playerState(PLAYER_1, List.of())));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1)).willReturn(waitingState(1));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_1);

            assertThat(interceptedEvents())
                    .containsExactly(new HandCardIntercepted(GAME_ID, ERA_NUMBER, 1, PLAYER_1, PLAYER_2, List.of()));
        }

        @Test
        @DisplayName("the target is never addressed, even when both players intercept each other")
        void targetReceivesNoInterceptionNotification() {
            var cardOfOne = new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I);
            var cardOfTwo = new PlayerState.CardInstance(UUID.randomUUID(), CardType.SUPPRESS, CardGrade.II);
            var currentRound = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1, PLAYER_2));
            RoundPlans.accept(
                    currentRound,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.INTERCEPT, CardGrade.I, null, null, null, PLAYER_2));
            RoundPlans.accept(
                    currentRound,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.INTERCEPT, CardGrade.I, null, null, null, PLAYER_1));

            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(currentRound));
            given(playerStateRepository.findAllByGameId(GAME_ID))
                    .willReturn(List.of(
                            playerState(PLAYER_1, List.of(cardOfOne)), playerState(PLAYER_2, List.of(cardOfTwo))));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_2)).willReturn(waitingState(1));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 1, PLAYER_2);

            var revealed = interceptedEvents();
            assertThat(revealed)
                    .hasSize(2)
                    .allSatisfy(event -> assertThat(event.playerId()).isNotEqualTo(event.targetPlayerId()));
            assertThat(revealed.stream().map(HandCardIntercepted::playerId).toList())
                    .containsExactlyInAnyOrder(PLAYER_1, PLAYER_2);
        }

        private ActionRound interceptRound(
                int eraNumber, int roundNumber, UUID interceptor, CardGrade grade, UUID target) {
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, eraNumber, roundNumber, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(interceptor));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            interceptor, UUID.randomUUID(), CardType.INTERCEPT, grade, null, null, null, target));
            return round;
        }

        private PlayerState playerState(UUID playerId, List<PlayerState.CardInstance> hand) {
            return PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    playerId,
                    Faction.ERASERS,
                    new PlayerState.PersistedState(hand, Set.of(), false, false));
        }

        private Optional<ActionRoundSagaState> waitingState(int roundNumber) {
            return Optional.of(new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    ERA_NUMBER,
                    roundNumber,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT));
        }

        private List<HandCardIntercepted> interceptedEvents() {
            var published = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(published.capture());
            return published.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(HandCardIntercepted.class::isInstance)
                    .map(HandCardIntercepted.class::cast)
                    .toList();
        }
    }

    @Nested
    @DisplayName("Obscure disguise and Revisionist exposure")
    class ObscureDisguiseAndExposureTests {

        @Test
        @DisplayName("Intercept of an obscured target with nothing revealed yet reveals decoys of the sampled size")
        void obscuredInterceptRevealsDecoys() {
            var hand = List.of(
                    new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I),
                    new PlayerState.CardInstance(UUID.randomUUID(), CardType.SCAN, CardGrade.II),
                    new PlayerState.CardInstance(UUID.randomUUID(), CardType.JAM, CardGrade.I));
            closeInterceptRound(2, CardGrade.II, obscuredState(PLAYER_2, hand, Set.of()));

            var revealed = interceptedEvents().getFirst().revealedCards();
            assertThat(revealed).hasSize(2);
            assertThat(revealed)
                    .extracting(HandCardIntercepted.RevealedCard::cardInstanceId)
                    .doesNotContainAnyElementsOf(hand.stream()
                            .map(PlayerState.CardInstance::cardInstanceId)
                            .toList())
                    .doesNotHaveDuplicates();
            assertThat(revealed)
                    .allSatisfy(card ->
                            assertThat(card.cardType().supportedGrades()).contains(card.grade()));
        }

        @Test
        @DisplayName("decoy count matches what a real sample of a short hand would reveal")
        void decoyCountMatchesShortHand() {
            var hand = List.of(new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I));
            closeInterceptRound(2, CardGrade.II, obscuredState(PLAYER_2, hand, Set.of()));

            var revealed = interceptedEvents().getFirst().revealedCards();
            assertThat(revealed).hasSize(1);
            assertThat(revealed.getFirst().cardInstanceId())
                    .isNotEqualTo(hand.getFirst().cardInstanceId());
        }

        @Test
        @DisplayName("two Intercepts on one obscured target at the same close sample one shared decoy hand")
        void interceptsShareOneDecoyHand() {
            var hand = List.of(new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I));
            closeInterceptRound(2, CardGrade.I, List.of(PLAYER_1, PLAYER_3), obscuredState(PLAYER_2, hand, Set.of()));

            var reveals = interceptedEvents();
            assertThat(reveals).hasSize(2);
            assertThat(reveals.get(0).revealedCards())
                    .as("a one-card decoy hand shows the same decoy to every Intercept, as a real hand would")
                    .isEqualTo(reveals.get(1).revealedCards())
                    .extracting(HandCardIntercepted.RevealedCard::cardInstanceId)
                    .doesNotContain(hand.getFirst().cardInstanceId());
        }

        @Test
        @DisplayName("a real card revealed earlier this era stays in the obscured target's decoy hand")
        void earlierRevealedCardStaysInDecoyHand() {
            var revealedEarlier = new PlayerState.CardInstance(UUID.randomUUID(), CardType.SWING, CardGrade.II);
            var unseen = new PlayerState.CardInstance(UUID.randomUUID(), CardType.JAM, CardGrade.I);
            closeInterceptRound(
                    2,
                    CardGrade.II,
                    obscuredState(
                            PLAYER_2, List.of(revealedEarlier, unseen), Set.of(revealedEarlier.cardInstanceId())));

            var revealed = interceptedEvents().getFirst().revealedCards();
            assertThat(revealed).hasSize(2);
            assertThat(revealed)
                    .extracting(HandCardIntercepted.RevealedCard::cardInstanceId)
                    .contains(revealedEarlier.cardInstanceId())
                    .doesNotContain(unseen.cardInstanceId());
        }

        @Test
        @DisplayName("Intercept of a non-obscured target reveals its hand and marks the revealed cards")
        void interceptMarksRevealedCardsOfNonObscuredTarget() {
            var card = new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH, CardGrade.I);
            var target = PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    PLAYER_2,
                    Faction.REVISIONISTS,
                    new PlayerState.PersistedState(List.of(card), Set.of(), false, false));
            closeInterceptRound(2, CardGrade.I, target);

            assertThat(interceptedEvents().getFirst().revealedCards())
                    .containsExactly(
                            new HandCardIntercepted.RevealedCard(card.cardInstanceId(), card.cardType(), card.grade()));
            assertThat(target.revealedCards()).containsExactly(card);
            then(playerStateRepository).should().save(target);
        }

        @Test
        @DisplayName("Trace omits an influencer obscured during the traced round and exposes nobody")
        void traceOmitsObscuredInfluencer() {
            var eventId = UUID.randomUUID();
            var roundOne = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(roundOne, obscure(PLAYER_2));
            var roundTwo = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            RoundPlans.accept(
                    roundTwo,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.PUSH, eventId, null, UUID.randomUUID()));
            RoundPlans.accept(
                    roundTwo,
                    new SubmittedAction.CardAction(
                            PLAYER_3, UUID.randomUUID(), CardType.PUSH, eventId, null, UUID.randomUUID()));
            var roundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    roundThree,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.TRACE, CardGrade.I, eventId, null, null, null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(roundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(roundOne));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(roundTwo));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(waitingState(ERA_NUMBER, 3));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);

            assertThat(tracedEvents())
                    .containsExactly(new InfluenceTraced(
                            GAME_ID, ERA_NUMBER, 3, PLAYER_1, eventId, List.of(PLAYER_3), List.of()));
            assertThat(internallyPublished(EraActionFactsFinalized.class))
                    .singleElement()
                    .extracting(EraActionFactsFinalized::tracedMimicPlayerIds)
                    .isEqualTo(List.of());
        }

        @Test
        @DisplayName("Trace across the era boundary omits a player obscured during the previous era's Round 3")
        void traceAcrossEraBoundaryOmitsObscuredInfluencer() {
            var eventId = UUID.randomUUID();
            var eraOneRoundTwo = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, 1, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(eraOneRoundTwo, obscure(PLAYER_2));
            var eraOneRoundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, 1, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(
                    eraOneRoundThree,
                    new SubmittedAction.CardAction(
                            PLAYER_2, UUID.randomUUID(), CardType.SUPPRESS, eventId, null, UUID.randomUUID()));
            var eraTwoRoundOne = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, 2, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    eraTwoRoundOne,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.TRACE, CardGrade.I, eventId, null, null, null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, 2, 1))
                    .willReturn(Optional.of(eraTwoRoundOne));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 1, 3))
                    .willReturn(Optional.of(eraOneRoundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 1, 2))
                    .willReturn(Optional.of(eraOneRoundTwo));
            given(stateManager.markSubmitted(GAME_ID, 2, 1, PLAYER_1)).willReturn(waitingState(2, 1));

            saga.handlePlayerSubmitted(GAME_ID, 2, 1, PLAYER_1);

            assertThat(tracedEvents())
                    .containsExactly(new InfluenceTraced(GAME_ID, 2, 1, PLAYER_1, eventId, List.of(), List.of()));
        }

        @Test
        @DisplayName("Round 3 records no exposure for Activist declarations or live Exposes")
        void finalRoundRecordsNoExposureForActivistFacts() {
            var declarer = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            declarer.declare(ActivistDeclarationMode.RALLY, UUID.randomUUID(), UUID.randomUUID());
            var exposer = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_3, false);
            exposer.expose(
                    PLAYER_2,
                    new ProbabilityInfluenceSignature(CardType.PUSH, UUID.randomUUID(), null, UUID.randomUUID()));
            given(activistEraStateRepository.findDeclaredByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(declarer));
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(exposer));
            closeRoundThree(new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of()));

            assertThat(tracedMimicPlayerIds()).isEmpty();
        }

        @Test
        @DisplayName("a Round 3 Trace of a Round 2 Mimic reports it and exposes the Revisionist before scoring")
        void roundThreeTraceOfMimicExposesRevisionist() {
            var eventId = UUID.randomUUID();
            closeRoundThreeTracing(PLAYER_1, eventId, mimicRound(ERA_NUMBER, 2, PLAYER_2, eventId));

            assertThat(tracedEvents())
                    .containsExactly(new InfluenceTraced(
                            GAME_ID, ERA_NUMBER, 3, PLAYER_1, eventId, List.of(PLAYER_2), List.of(PLAYER_2)));
            assertThat(tracedMimicPlayerIds()).containsExactly(PLAYER_2);
        }

        @Test
        @DisplayName("a Revisionist tracing their own Mimic is not exposed")
        void selfTraceDoesNotExpose() {
            var eventId = UUID.randomUUID();
            closeRoundThreeTracing(PLAYER_2, eventId, mimicRound(ERA_NUMBER, 2, PLAYER_2, eventId));

            assertThat(tracedEvents())
                    .containsExactly(new InfluenceTraced(
                            GAME_ID, ERA_NUMBER, 3, PLAYER_2, eventId, List.of(PLAYER_2), List.of(PLAYER_2)));
            assertThat(tracedMimicPlayerIds()).isEmpty();
        }

        @Test
        @DisplayName("a Mimic in a round covered by Obscure is neither traced nor exposed")
        void obscuredMimicIsNotExposed() {
            var eventId = UUID.randomUUID();
            var roundOne = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2));
            RoundPlans.accept(roundOne, obscure(PLAYER_2));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 1))
                    .willReturn(Optional.of(roundOne));
            closeRoundThreeTracing(PLAYER_1, eventId, mimicRound(ERA_NUMBER, 2, PLAYER_2, eventId));

            assertThat(tracedEvents())
                    .containsExactly(
                            new InfluenceTraced(GAME_ID, ERA_NUMBER, 3, PLAYER_1, eventId, List.of(), List.of()));
            assertThat(tracedMimicPlayerIds()).isEmpty();
        }

        @Test
        @DisplayName("a Round 1 Trace of the previous era's Round 3 Mimic exposes the Revisionist in the tracing era")
        void eraCrossingTraceExposesInTracingEra() {
            var eventId = UUID.randomUUID();
            var eraTwoRoundOne = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, 2, 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_1));
            RoundPlans.accept(
                    eraTwoRoundOne,
                    new SubmittedAction.CardAction(
                            PLAYER_1, UUID.randomUUID(), CardType.TRACE, CardGrade.I, eventId, null, null, null));
            var eraTwoRoundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, 2, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, 2, 3))
                    .willReturn(Optional.of(eraTwoRoundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 2, 1))
                    .willReturn(Optional.of(eraTwoRoundOne));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 1, 3))
                    .willReturn(Optional.of(mimicRound(1, 3, PLAYER_2, eventId)));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 1, 2))
                    .willReturn(Optional.empty());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 2, 2))
                    .willReturn(Optional.empty());
            given(stateManager.markSubmitted(GAME_ID, 2, 3, PLAYER_1)).willReturn(waitingState(2, 3));

            saga.handlePlayerSubmitted(GAME_ID, 2, 3, PLAYER_1);

            assertThat(internallyPublished(EraActionFactsFinalized.class))
                    .singleElement()
                    .satisfies(facts -> {
                        assertThat(facts.eraNumber()).isEqualTo(2);
                        assertThat(facts.tracedMimicPlayerIds()).containsExactly(PLAYER_2);
                    });
        }

        private ActionRound mimicRound(int eraNumber, int roundNumber, UUID revisionistId, UUID eventId) {
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, eraNumber, roundNumber, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(revisionistId));
            RoundPlans.accept(
                    round,
                    new SubmittedAction.SpecialActionSubmission(
                            revisionistId,
                            Faction.REVISIONISTS,
                            SpecialAction.MIMIC,
                            null,
                            null,
                            eventId,
                            UUID.randomUUID(),
                            null));
            return round;
        }

        private void closeRoundThreeTracing(UUID tracerId, UUID eventId, ActionRound roundTwo) {
            var roundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(tracerId));
            RoundPlans.accept(
                    roundThree,
                    new SubmittedAction.CardAction(
                            tracerId, UUID.randomUUID(), CardType.TRACE, CardGrade.I, eventId, null, null, null));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(roundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(roundTwo));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, tracerId)).willReturn(waitingState(ERA_NUMBER, 3));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, tracerId);
        }

        private List<UUID> tracedMimicPlayerIds() {
            return internallyPublished(EraActionFactsFinalized.class).getFirst().tracedMimicPlayerIds();
        }

        private void closeRoundThree(ActionRound roundTwo) {
            var roundThree = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 3, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of());
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 3))
                    .willReturn(Optional.of(roundThree));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(roundTwo));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1)).willReturn(waitingState(ERA_NUMBER, 3));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 3, PLAYER_1);
        }

        @Test
        void exposeAgainstAmplifyOrDisguisedDecoyPublishesNoSignature() {
            var activistState = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            activistState.expose(PLAYER_2, null);
            closeExposeRoundTwo(activistState, false);

            assertThat(publishedPayloads(ExposeSignatureRevealed.class)).isEmpty();
        }

        @Test
        void cancelledExposePublishesNoSignature() {
            var activistState = new ActivistEraState(UUID.randomUUID(), GAME_ID, ERA_NUMBER, PLAYER_1, false);
            activistState.expose(
                    PLAYER_2,
                    new ProbabilityInfluenceSignature(CardType.PUSH, UUID.randomUUID(), null, UUID.randomUUID()));
            closeExposeRoundTwo(activistState, true);

            assertThat(publishedPayloads(ExposeSignatureRevealed.class)).isEmpty();
        }

        private void closeExposeRoundTwo(ActivistEraState activistState, boolean cancelled) {
            given(activistEraStateRepository.findExposedByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .willReturn(List.of(activistState));
            var playerIds = cancelled ? List.of(PLAYER_1, PLAYER_3) : List.of(PLAYER_1);
            var roundTwo = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, 2, TIMER_SECONDS, RoundPlans.DEADLINE),
                    playerIds);
            RoundPlans.accept(
                    roundTwo,
                    new SubmittedAction.SpecialActionSubmission(
                            PLAYER_1, Faction.ACTIVISTS, SpecialAction.EXPOSE, null, null, null, null, PLAYER_2));
            if (cancelled) {
                RoundPlans.accept(roundTwo, nullify(PLAYER_3, PLAYER_1));
            }
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA_NUMBER, 2))
                    .willReturn(Optional.of(roundTwo));
            var lastSubmittedPlayer = cancelled ? PLAYER_3 : PLAYER_1;
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, 2, lastSubmittedPlayer))
                    .willReturn(waitingState(ERA_NUMBER, 2));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, 2, lastSubmittedPlayer);
        }

        private void closeInterceptRound(int roundNumber, CardGrade grade, PlayerState target) {
            closeInterceptRound(roundNumber, grade, List.of(PLAYER_1), target);
        }

        private void closeInterceptRound(
                int roundNumber, CardGrade grade, List<UUID> interceptorIds, PlayerState target) {
            var round = new ActionRound(
                    UUID.randomUUID(),
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, roundNumber, TIMER_SECONDS, RoundPlans.DEADLINE),
                    interceptorIds);
            interceptorIds.forEach(interceptorId -> RoundPlans.accept(
                    round,
                    new SubmittedAction.CardAction(
                            interceptorId, UUID.randomUUID(), CardType.INTERCEPT, grade, null, null, null, PLAYER_2)));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, roundNumber))
                    .willReturn(Optional.of(round));
            lenient()
                    .when(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(
                            GAME_ID, ERA_NUMBER, roundNumber - 1))
                    .thenReturn(Optional.of(new ActionRound(
                            UUID.randomUUID(),
                            new ActionRoundConfig(
                                    GAME_ID, ERA_NUMBER, roundNumber - 1, TIMER_SECONDS, RoundPlans.DEADLINE),
                            List.of())));
            lenient()
                    .when(futureEventDefinitionPort.findByGameIdAndEraNumber(GAME_ID, ERA_NUMBER))
                    .thenReturn(List.of());
            lenient()
                    .when(gameRules.cardCategoryWeights())
                    .thenReturn(Map.of(
                            CardCategory.PROBABILITY_SHIFTER, 35,
                            CardCategory.INFORMATION, 25,
                            CardCategory.DISRUPTION, 25,
                            CardCategory.PARADOX, 15));
            lenient()
                    .when(gameRules.cardGradeWeights())
                    .thenReturn(Map.of(CardGrade.I, 60, CardGrade.II, 30, CardGrade.III, 10));
            given(playerStateRepository.findAllByGameId(GAME_ID))
                    .willReturn(List.of(
                            PlayerState.reconstitute(
                                    UUID.randomUUID(),
                                    GAME_ID,
                                    PLAYER_1,
                                    Faction.ERASERS,
                                    new PlayerState.PersistedState(List.of(), Set.of(), false, false)),
                            target));
            given(stateManager.markSubmitted(GAME_ID, ERA_NUMBER, roundNumber, PLAYER_1))
                    .willReturn(waitingState(ERA_NUMBER, roundNumber));

            saga.handlePlayerSubmitted(GAME_ID, ERA_NUMBER, roundNumber, PLAYER_1);
        }

        private PlayerState obscuredState(
                UUID playerId, List<PlayerState.CardInstance> hand, Set<UUID> revealedCardInstanceIds) {
            return PlayerState.reconstitute(
                    UUID.randomUUID(),
                    GAME_ID,
                    playerId,
                    Faction.REVISIONISTS,
                    new PlayerState.PersistedState(hand, revealedCardInstanceIds, false, true));
        }

        private SubmittedAction.SpecialActionSubmission obscure(UUID playerId) {
            return new SubmittedAction.SpecialActionSubmission(
                    playerId, Faction.REVISIONISTS, SpecialAction.OBSCURE, null, null, null, null, null);
        }

        private Optional<ActionRoundSagaState> waitingState(int eraNumber, int roundNumber) {
            return Optional.of(new ActionRoundSagaState(
                    UUID.randomUUID(),
                    GAME_ID,
                    eraNumber,
                    roundNumber,
                    ActionRoundSagaStatus.WAITING,
                    List.of(),
                    TIMER_EXPIRES_AT));
        }

        private <T> List<T> internallyPublished(Class<T> type) {
            var published = ArgumentCaptor.forClass(Object.class);
            then(actionEventPublisher).should(atLeast(0)).publishInternally(published.capture());
            return published.getAllValues().stream()
                    .filter(type::isInstance)
                    .map(type::cast)
                    .toList();
        }

        private List<HandCardIntercepted> interceptedEvents() {
            return publishedPayloads(HandCardIntercepted.class);
        }

        private List<InfluenceTraced> tracedEvents() {
            return publishedPayloads(InfluenceTraced.class);
        }

        private <T> List<T> publishedPayloads(Class<T> type) {
            var published = ArgumentCaptor.<DomainEventEnvelope>captor();
            then(actionEventPublisher).should(atLeastOnce()).publish(published.capture());
            return published.getAllValues().stream()
                    .map(DomainEventEnvelope::payload)
                    .filter(type::isInstance)
                    .map(type::cast)
                    .toList();
        }
    }

    @Nested
    @DisplayName("Race condition — concurrent close attempts")
    class RaceConditionTests {

        @Test
        @DisplayName(
                "two concurrent timer fires — second finds AlreadyClosing, completes saga without duplicate events")
        void concurrentTimerFires_secondFindsAlreadyClosing() {
            // given — first timer fire closes the round
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            var sagaId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(PLAYER_2, PLAYER_3),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));

            // when — first fire
            saga.handleTimerExpiry(sagaId);

            // then — verify events were published once
            then(actionEventPublisher).should(times(1)).publish(envelopeWithPayload(ActionRoundTimerExpired.class));
            then(actionEventPublisher).should(times(1)).publish(envelopeWithPayload(RoundSummaryPublished.class));
            then(actionEventPublisher).should(times(1)).publishRoundClosed(any());
            then(stateManager).should(times(1)).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
        }

        @Test
        @DisplayName("timer fires after all-submitted — saga already COMPLETED, no-op")
        void timerFiresAfterAllSubmitted_sagaCompleted_noop() {
            // given
            var sagaId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.COMPLETED,
                    List.of(),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));

            // when
            saga.handleTimerExpiry(sagaId);

            // then
            then(stateManager).should(never()).markClosing(any(), any(int.class), any(int.class));
            then(actionRoundRepository)
                    .should(never())
                    .findByGameIdAndEraNumberAndRoundNumberWithLock(any(), any(int.class), any(int.class));
        }
    }

    @Nested
    @DisplayName("Event ordering")
    class EventOrderingTests {

        @Test
        @DisplayName("Closed outcome — events published in correct order")
        void closedOutcome_eventsPublishedInCorrectOrder() {
            // given
            var roundId = UUID.randomUUID();
            var round = new ActionRound(
                    roundId,
                    new ActionRoundConfig(GAME_ID, ERA_NUMBER, ROUND_NUMBER, TIMER_SECONDS, RoundPlans.DEADLINE),
                    List.of(PLAYER_2, PLAYER_3));
            given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(
                            GAME_ID, ERA_NUMBER, ROUND_NUMBER))
                    .willReturn(Optional.of(round));

            var sagaId = UUID.randomUUID();
            var state = new ActionRoundSagaState(
                    sagaId,
                    GAME_ID,
                    ERA_NUMBER,
                    ROUND_NUMBER,
                    ActionRoundSagaStatus.WAITING,
                    List.of(PLAYER_2, PLAYER_3),
                    TIMER_EXPIRES_AT);
            given(stateManager.findBySagaId(sagaId)).willReturn(Optional.of(state));

            // when
            saga.handleTimerExpiry(sagaId);

            // then — verify order using inOrder
            var ordered = inOrder(actionEventPublisher, actionRoundRepository, stateManager);
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(ActionRoundTimerExpired.class));
            then(actionRoundRepository).should(ordered).save(any(ActionRound.class));
            then(actionEventPublisher).should(ordered).publishRoundClosed(any());
            then(actionEventPublisher).should(ordered).publish(envelopeWithPayload(RoundSummaryPublished.class));
            then(stateManager).should(ordered).complete(GAME_ID, ERA_NUMBER, ROUND_NUMBER);
        }
    }
}
