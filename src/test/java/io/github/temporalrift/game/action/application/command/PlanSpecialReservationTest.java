package io.github.temporalrift.game.action.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.ActivistMomentumEligibility;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.FactionRequiredException;
import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.actionround.InvalidSpecialActionException;
import io.github.temporalrift.game.action.domain.actionround.JammedPlayerException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForEraException;
import io.github.temporalrift.game.action.domain.actionround.SpecialActionNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.actionround.UnknownActionTargetException;
import io.github.temporalrift.game.action.domain.activisterastate.ActivistEraState;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeTargetNotEligibleException;
import io.github.temporalrift.game.action.domain.activisterastate.ExposeUnavailableException;
import io.github.temporalrift.game.action.domain.activisterastate.ProbabilityInfluenceSignature;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.playerstate.PlayerStateNotFoundException;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.SealGameUsageRepository;
import io.github.temporalrift.game.action.domain.port.out.SpecialActionEraUsageRepository;
import io.github.temporalrift.game.action.domain.specialactionerausage.SealGameBudgetExhaustedException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraBudgetExhaustedException;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraUsage;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;

@ExtendWith(MockitoExtension.class)
@DisplayName("PlanSpecialReservation")
class PlanSpecialReservationTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();
    static final int ERA = 1;
    static final int ROUND = 1;

    @Mock
    ActionRoundRepository actionRoundRepository;

    @Mock
    ActivistEraStateRepository activistEraStateRepository;

    @Mock
    SpecialActionEraUsageRepository specialActionEraUsageRepository;

    @Mock
    SealGameUsageRepository sealGameUsageRepository;

    @Mock
    GameRulesPort gameRules;

    @Mock
    GameEraLimits eraLimits;

    @Mock
    PlayerState playerState;

    @Mock
    ActionTargetValidator actionTargetValidator;

    @Mock
    ActivistMomentumEligibility momentumEligibility;

    @Mock
    GameParticipantValidator gameParticipantValidator;

    @Mock
    StalledEventTargetLock stalledEventTargetLock;

    @InjectMocks
    PlanSpecialReservation validator;

    @ParameterizedTest
    @EnumSource(
            value = SpecialAction.class,
            names = {
                "ANNIHILATE",
                "SEAL",
                "FORESIGHT",
                "REWRITE",
                "MIMIC",
                "CASCADE",
                "THREAD",
                "REWEAVE",
                "FULFILLMENT"
            })
    @DisplayName("stalled event target — rejects without spending usage or recording a submission")
    void validateStalledEventTargetIsRejectedWithoutSpending(SpecialAction specialAction) {
        // RALLY and MOMENTUM are deliberately absent: the submission contract rejects them
        // unconditionally, so they can never reach the stalled-event lock through this validator.
        var targetEventId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(specialAction, targetEventId, UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(factionFor(specialAction));
        given(playerState.isJammed()).willReturn(false);
        willThrow(InvalidActionTargetException.stalledEventTarget(targetEventId))
                .given(stalledEventTargetLock)
                .requireEventNotStalled(GAME_ID, ERA, 2, targetEventId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, 2, plan, playerState))
                .withMessageContaining(targetEventId.toString());

        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    private static Faction factionFor(SpecialAction specialAction) {
        return switch (specialAction) {
            case ANNIHILATE, CASCADE -> Faction.ERASERS;
            case SEAL, FORESIGHT, FULFILLMENT -> Faction.PROPHETS;
            case REWRITE, MIMIC -> Faction.REVISIONISTS;
            case THREAD, REWEAVE -> Faction.WEAVERS;
            default -> throw new IllegalArgumentException("Not an event-targeting special: " + specialAction);
        };
    }

    @Test
    @DisplayName("player faction missing — throws FactionRequiredException")
    void validatePlayerFactionMissing() {

        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.SEAL, null, null, null));

        given(playerState.faction()).willReturn(null);

        assertThatExceptionOfType(FactionRequiredException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("player is jammed — throws JammedPlayerException before submitting")
    void validateJammedPlayer() {

        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.ANNIHILATE, null, null, null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(true);

        assertThatExceptionOfType(JammedPlayerException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName(
            "faction does not own the special action — throws InvalidSpecialActionException before " + "submitting")
    void validateFactionDoesNotOwnSpecialAction() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.SEAL, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);

        assertThatExceptionOfType(InvalidSpecialActionException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("THREAD — validates the current-era target coordinate like every other special ")
    void validateThreadValidatesTargetCoordinates() {

        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.THREAD, targetEventId, targetOutcomeId, null));

        given(playerState.faction()).willReturn(Faction.WEAVERS);
        Mockito.lenient().when(gameRules.factionBetLatestRound()).thenReturn(2);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        then(actionTargetValidator).should().validate(GAME_ID, ERA, targetEventId, targetOutcomeId);
        assertThat(action)
                .isEqualTo(new SubmittedAction.SpecialActionSubmission(
                        PLAYER_ID,
                        Faction.WEAVERS,
                        SpecialAction.THREAD,
                        null,
                        null,
                        targetEventId,
                        targetOutcomeId,
                        null));
    }

    @Test
    @DisplayName("THREAD missing its target coordinate — throws InvalidActionTargetException before " + "submitting")
    void validateThreadMissingTargetRejectsBeforeSubmitting() {

        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.THREAD, null, null, null));

        given(playerState.faction()).willReturn(Faction.WEAVERS);
        Mockito.lenient().when(gameRules.factionBetLatestRound()).thenReturn(2);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("REWEAVE — validates the current-era target coordinate like THREAD ")
    void validateReweaveValidatesTargetCoordinates() {

        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.REWEAVE, targetEventId, targetOutcomeId, null));

        given(playerState.faction()).willReturn(Faction.WEAVERS);
        Mockito.lenient().when(gameRules.factionBetLatestRound()).thenReturn(2);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        then(actionTargetValidator).should().validate(GAME_ID, ERA, targetEventId, targetOutcomeId);
        assertThat(action)
                .isEqualTo(new SubmittedAction.SpecialActionSubmission(
                        PLAYER_ID,
                        Faction.WEAVERS,
                        SpecialAction.REWEAVE,
                        null,
                        null,
                        targetEventId,
                        targetOutcomeId,
                        null));
    }

    @Test
    @DisplayName("REWEAVE missing its target coordinate — throws InvalidActionTargetException before " + "submitting")
    void validateReweaveMissingTargetRejectsBeforeSubmitting() {

        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.REWEAVE, null, null, null));

        given(playerState.faction()).willReturn(Faction.WEAVERS);
        Mockito.lenient().when(gameRules.factionBetLatestRound()).thenReturn(2);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("every faction representative special — valid path submits through normal commands")
    void validateRepresentativeSpecialPerFactionSubmits() {
        record FactionCase(Faction faction, SpecialAction special, UUID event, UUID outcome, UUID player) {}
        var cases = List.of(
                new FactionCase(Faction.ERASERS, SpecialAction.CASCADE, UUID.randomUUID(), UUID.randomUUID(), null),
                new FactionCase(Faction.PROPHETS, SpecialAction.FORESIGHT, UUID.randomUUID(), UUID.randomUUID(), null),
                new FactionCase(Faction.PROPHETS, SpecialAction.FULFILLMENT, UUID.randomUUID(), null, null),
                new FactionCase(
                        Faction.REVISIONISTS, SpecialAction.REWRITE, UUID.randomUUID(), UUID.randomUUID(), null),
                new FactionCase(Faction.REVISIONISTS, SpecialAction.OBSCURE, null, null, null),
                new FactionCase(Faction.WEAVERS, SpecialAction.TAPESTRY, null, null, null));
        for (var c : cases) {
            var plan = new RoundPlan(
                    UUID.randomUUID(),
                    PLAYER_ID,
                    null,
                    new RoundPlan.Special(c.special(), c.event(), c.outcome(), c.player()));

            given(playerState.faction()).willReturn(c.faction());
            given(playerState.isJammed()).willReturn(false);
            given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());
            given(eraLimits.maxEras(GAME_ID)).willReturn(5);
            given(gameRules.factionBetLatestRound()).willReturn(2);

            var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

            assertThat(action)
                    .isEqualTo(new SubmittedAction.SpecialActionSubmission(
                            PLAYER_ID, c.faction(), c.special(), null, null, c.event(), c.outcome(), c.player()));
            Mockito.reset(playerState);
        }
    }

    @Test
    @DisplayName("CASCADE in the final era — rejected before any budget or round submission")
    void validateFinalEraCascadeRejectedWithoutSpending() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.CASCADE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);

        assertThatExceptionOfType(SpecialActionNotEligibleForEraException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, 5, ROUND, plan, playerState));
        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("ANNIHILATE before the earliest round — rejected without spending the era budget")
    void validateAnnihilateBeforeEarliestRoundRejectedWithoutSpending() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.ANNIHILATE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.annihilateEarliestRound()).willReturn(2);

        assertThatExceptionOfType(SpecialActionNotEligibleForRoundException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, 1, plan, playerState));
        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @CsvSource({"1,1", "2,2", "2,3", "3,3"})
    @DisplayName("ANNIHILATE at or after the earliest round — accepted and claims the era budget")
    void validateAnnihilateAtOrAfterEarliestRoundAccepted(int earliestRound, int roundNumber) {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.ANNIHILATE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.annihilateEarliestRound()).willReturn(earliestRound);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.ANNIHILATE));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.empty());

        var action = validator.validateAndReserve(GAME_ID, ERA, roundNumber, plan, playerState);

        then(specialActionEraUsageRepository).should().save(any(SpecialActionEraUsage.class));
        assertThat(action).isNotNull();
    }

    @Test
    @DisplayName("a special other than ANNIHILATE before the earliest round — unaffected")
    void validateOtherSpecialBeforeEarliestRoundAccepted() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.CORRUPT, null, null, UUID.randomUUID()));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.annihilateEarliestRound()).willReturn(2);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        var action = validator.validateAndReserve(GAME_ID, ERA, 1, plan, playerState);

        assertThat(action).isNotNull();
    }

    @ParameterizedTest
    @CsvSource({"1,2", "2,3", "1,3"})
    @DisplayName("REWRITE after the latest round — rejected without claiming the era budget or submitting")
    void validateRewriteAfterLatestRoundRejectedWithoutSpending(int latestRound, int roundNumber) {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.REWRITE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.REVISIONISTS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.factionBetLatestRound()).willReturn(latestRound);

        assertThatExceptionOfType(SpecialActionNotEligibleForRoundException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, roundNumber, plan, playerState));
        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @CsvSource({"THREAD,WEAVERS", "REWEAVE,WEAVERS", "FULFILLMENT,PROPHETS"})
    @DisplayName("a faction bet after the window — rejected without claiming the era budget or submitting")
    void validateFactionBetAfterWindowRejectedWithoutSpending(SpecialAction special, Faction faction) {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(
                        special,
                        UUID.randomUUID(),
                        special == SpecialAction.FULFILLMENT ? null : UUID.randomUUID(),
                        null));

        given(playerState.faction()).willReturn(faction);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.factionBetLatestRound()).willReturn(2);

        assertThatExceptionOfType(SpecialActionNotEligibleForRoundException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, 3, plan, playerState));
        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    @ParameterizedTest
    @CsvSource({"1,1", "2,1", "2,2"})
    @DisplayName("REWRITE up to the latest round — accepted and claims the era budget")
    void validateRewriteUpToLatestRoundAccepted(int latestRound, int roundNumber) {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.REWRITE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.REVISIONISTS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.factionBetLatestRound()).willReturn(latestRound);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.REWRITE));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.empty());

        var action = validator.validateAndReserve(GAME_ID, ERA, roundNumber, plan, playerState);

        then(specialActionEraUsageRepository).should().save(any(SpecialActionEraUsage.class));
        assertThat(action).isNotNull();
    }

    @Test
    @DisplayName("a second REWRITE in the era — rejected by the era budget and the round is untouched")
    void validateSecondRewriteInEraRejectedByEraBudget() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.REWRITE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.REVISIONISTS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(gameRules.factionBetLatestRound()).willReturn(2);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.REWRITE));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.of(SpecialActionEraUsage.reconstitute(
                        UUID.randomUUID(), GAME_ID, ERA, PLAYER_ID, Set.of(SpecialAction.REWRITE))));

        assertThatExceptionOfType(SpecialActionEraBudgetExhaustedException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, 2, plan, playerState));
        then(specialActionEraUsageRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("OBSCURE in round 3 — rejected without saving era usage or submitting")
    void validateRoundThreeObscureRejectedWithoutSpending() {

        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.OBSCURE, null, null, null));

        given(playerState.faction()).willReturn(Faction.REVISIONISTS);
        given(playerState.isJammed()).willReturn(false);
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);

        assertThatExceptionOfType(SpecialActionNotEligibleForRoundException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, 3, plan, playerState));
        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("MIMIC — era-budgeted valid path claims budget ")
    void validateMimicClaimsEraBudget() {

        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.MIMIC, targetEventId, targetOutcomeId, null));

        given(playerState.faction()).willReturn(Faction.REVISIONISTS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.MIMIC));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.empty());

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        var captor = ArgumentCaptor.forClass(SpecialActionEraUsage.class);
        then(specialActionEraUsageRepository).should().save(captor.capture());
        assertThat(captor.getValue().claimedSpecials()).containsExactly(SpecialAction.MIMIC);
        assertThat(action).isNotNull();
        then(sealGameUsageRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("builds a SpecialActionSubmission carrying the resolved faction and command fields")
    void buildsSubmissionWithResolvedFaction() {

        var targetPlayerId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.CORRUPT, null, null, targetPlayerId));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        then(gameParticipantValidator).should().requireParticipant(GAME_ID, targetPlayerId);
        assertThat(action)
                .isEqualTo(new SubmittedAction.SpecialActionSubmission(
                        PLAYER_ID, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null, null, targetPlayerId));
    }

    @Test
    @DisplayName(
            "Corrupt targeting a player not in this game — throws PlayerStateNotFoundException before " + "submitting")
    void validateCorruptTargetingNonOpponentRejectsBeforeSubmitting() {

        var targetPlayerId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.CORRUPT, null, null, targetPlayerId));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());
        willThrow(new PlayerStateNotFoundException(GAME_ID, targetPlayerId))
                .given(gameParticipantValidator)
                .requireParticipant(GAME_ID, targetPlayerId);

        assertThatExceptionOfType(PlayerStateNotFoundException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("target does not belong to current game/era — propagates UnknownActionTargetException")
    void validateUnknownActionTargetPropagates() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.SEAL, UUID.randomUUID(), UUID.randomUUID(), null));
        willThrow(new UnknownActionTargetException(plan.special().targetEventId()))
                .given(actionTargetValidator)
                .validate(any(), eq(ERA), any(), any());

        assertThatExceptionOfType(UnknownActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
        then(actionRoundRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Activist Expose outside Round 2 — rejects before submitting")
    void validateActivistExposeOutsideRoundTwoRejectsBeforeSubmitting() {
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.EXPOSE, null, null, UUID.randomUUID()));

        given(playerState.faction()).willReturn(Faction.ACTIVISTS);
        given(playerState.isJammed()).willReturn(false);

        assertThatExceptionOfType(ExposeUnavailableException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, 1, plan, playerState));

        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
        then(activistEraStateRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Activist Expose missing targetPlayerId — rejected before recordExpose runs")
    void validateActivistExposeWithoutTargetPlayerRejectsBeforeRecordExpose() {
        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.EXPOSE, null, null, null));

        given(playerState.faction()).willReturn(Faction.ACTIVISTS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, 2, 2, plan, playerState));

        then(actionRoundRepository).should(never()).findByGameIdAndEraNumberAndRoundNumber(any(), anyInt(), anyInt());
        then(activistEraStateRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Activist Expose carrying a targetEventId — rejected before recordExpose runs")
    void validateActivistExposeCarryingTargetEventRejectsBeforeRecordExpose() {
        var targetPlayerId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.EXPOSE, UUID.randomUUID(), null, targetPlayerId));

        given(playerState.faction()).willReturn(Faction.ACTIVISTS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, 2, 2, plan, playerState));

        then(actionRoundRepository).should(never()).findByGameIdAndEraNumberAndRoundNumber(any(), anyInt(), anyInt());
        then(activistEraStateRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("Activist Expose in Round 2 — records the Round-1 probability signature")
    void validateActivistExposeRecordsRoundOneProbabilitySignature() {
        var targetPlayerId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.EXPOSE, null, null, targetPlayerId));
        var roundOne = mock(ActionRound.class);
        var roundOneCard = new SubmittedAction.CardAction(
                targetPlayerId, UUID.randomUUID(), CardType.PUSH, targetEventId, sourceOutcomeId, targetOutcomeId);

        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 2, 1))
                .willReturn(Optional.of(roundOne));
        given(roundOne.submittedActions()).willReturn(List.of(roundOneCard));

        given(playerState.faction()).willReturn(Faction.ACTIVISTS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());
        given(activistEraStateRepository.findByGameIdAndEraNumberAndActivistPlayerId(GAME_ID, 2, PLAYER_ID))
                .willReturn(Optional.empty());

        validator.validateAndReserve(GAME_ID, 2, 2, plan, playerState);

        var state = ArgumentCaptor.forClass(ActivistEraState.class);
        then(activistEraStateRepository).should().save(state.capture());
        assertThat(state.getValue().exposedPlayerId()).isEqualTo(targetPlayerId);
        assertThat(state.getValue().exposedSignature())
                .isEqualTo(new ProbabilityInfluenceSignature(
                        CardType.PUSH, targetEventId, sourceOutcomeId, targetOutcomeId));
    }

    @ParameterizedTest
    @EnumSource(
            value = CardType.class,
            names = {"SUPPRESS", "SWING", "AMPLIFY", "DECOY"})
    void validateActivistExposeAcceptsEveryPublicProbabilityShifterCard(CardType cardType) {
        var targetPlayerId = UUID.randomUUID();
        SubmittedAction.CardAction roundOneCard = cardType == CardType.DECOY
                ? new SubmittedAction.CardAction(
                        targetPlayerId,
                        UUID.randomUUID(),
                        cardType,
                        CardGrade.I,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        CardCategory.PROBABILITY_SHIFTER)
                : new SubmittedAction.CardAction(
                        targetPlayerId,
                        UUID.randomUUID(),
                        cardType,
                        UUID.randomUUID(),
                        cardType == CardType.SWING ? UUID.randomUUID() : null,
                        UUID.randomUUID());
        stubExposeAgainst(List.of(roundOneCard));

        validator.validateAndReserve(GAME_ID, 2, 2, exposePlan(targetPlayerId), playerState);

        var state = ArgumentCaptor.forClass(ActivistEraState.class);
        then(activistEraStateRepository).should().save(state.capture());
        assertThat(state.getValue().exposedPlayerId()).isEqualTo(targetPlayerId);
        if (cardType == CardType.AMPLIFY || cardType == CardType.DECOY) {
            assertThat(state.getValue().exposedSignature()).isNull();
        } else {
            assertThat(state.getValue().exposedSignature().type()).isEqualTo(cardType);
        }
    }

    @Test
    void validateActivistExposeRejectsNonProbabilityCardUsingItsPublicCategory() {
        var targetPlayerId = UUID.randomUUID();
        var card = new SubmittedAction.CardAction(
                targetPlayerId,
                UUID.randomUUID(),
                CardType.INTERCEPT,
                CardGrade.I,
                null,
                null,
                null,
                UUID.randomUUID());
        stubExposeAgainst(List.of(card));
        var plan = exposePlan(targetPlayerId);

        assertThatExceptionOfType(ExposeTargetNotEligibleException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, 2, 2, plan, playerState))
                .withMessageContaining("publicly play a Probability Shifter card");
        then(activistEraStateRepository).shouldHaveNoInteractions();
    }

    @Test
    void validateActivistExposeRejectsRoundOneSkip() {
        var targetPlayerId = UUID.randomUUID();
        stubExposeAgainst(List.of());
        var plan = exposePlan(targetPlayerId);

        assertThatExceptionOfType(ExposeTargetNotEligibleException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, 2, 2, plan, playerState));
        then(activistEraStateRepository).shouldHaveNoInteractions();
    }

    @Test
    void validateActivistExposeRejectsRoundOneSpecial() {
        var targetPlayerId = UUID.randomUUID();
        stubExposeAgainst(List.of(new SubmittedAction.SpecialActionSubmission(
                targetPlayerId,
                Faction.ERASERS,
                SpecialAction.SEAL,
                null,
                null,
                UUID.randomUUID(),
                UUID.randomUUID(),
                null)));
        var plan = exposePlan(targetPlayerId);

        assertThatExceptionOfType(ExposeTargetNotEligibleException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, 2, 2, plan, playerState));
        then(activistEraStateRepository).shouldHaveNoInteractions();
    }

    private RoundPlan exposePlan(UUID targetPlayerId) {
        return new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.EXPOSE, null, null, targetPlayerId));
    }

    private void stubExposeAgainst(List<SubmittedAction> roundOneActions) {
        var roundOne = mock(ActionRound.class);

        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumber(GAME_ID, 2, 1))
                .willReturn(Optional.of(roundOne));
        given(roundOne.submittedActions()).willReturn(roundOneActions);

        given(playerState.faction()).willReturn(Faction.ACTIVISTS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(Set.of());
        if (!roundOneActions.isEmpty()
                && roundOneActions.getFirst().publicCategory().orElse(null) == CardCategory.PROBABILITY_SHIFTER) {
            given(activistEraStateRepository.findByGameIdAndEraNumberAndActivistPlayerId(GAME_ID, 2, PLAYER_ID))
                    .willReturn(Optional.empty());
        }
    }

    @Test
    @DisplayName("budgeted special never used this era — claims the budget ")
    void validateBudgetedSpecialFirstUseClaims() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.ANNIHILATE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.ANNIHILATE, SpecialAction.SEAL));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.empty());

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        var captor = ArgumentCaptor.forClass(SpecialActionEraUsage.class);
        then(specialActionEraUsageRepository).should().save(captor.capture());
        assertThat(captor.getValue().claimedSpecials()).containsExactly(SpecialAction.ANNIHILATE);
        assertThat(action).isNotNull();
    }

    @Test
    @DisplayName("budgeted special already used this era — throws before submitting and does not re-save")
    void validateBudgetedSpecialSecondUseRejectsBeforeSubmitting() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.ANNIHILATE, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.ANNIHILATE, SpecialAction.SEAL));
        var alreadyUsed = SpecialActionEraUsage.reconstitute(
                UUID.randomUUID(), GAME_ID, ERA, PLAYER_ID, EnumSet.of(SpecialAction.ANNIHILATE));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.of(alreadyUsed));

        assertThatExceptionOfType(SpecialActionEraBudgetExhaustedException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
        then(specialActionEraUsageRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("different budgeted special used this era — the new special's budget is independent")
    void validateBudgetedSpecialIndependentPerSpecialType() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.CORRUPT, null, null, UUID.randomUUID()));

        given(playerState.faction()).willReturn(Faction.ERASERS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials())
                .willReturn(EnumSet.of(SpecialAction.ANNIHILATE, SpecialAction.CORRUPT));
        var alreadyUsedAnnihilate = SpecialActionEraUsage.reconstitute(
                UUID.randomUUID(), GAME_ID, ERA, PLAYER_ID, EnumSet.of(SpecialAction.ANNIHILATE));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.of(alreadyUsedAnnihilate));

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        var captor = ArgumentCaptor.forClass(SpecialActionEraUsage.class);
        then(specialActionEraUsageRepository).should().save(captor.capture());
        assertThat(captor.getValue().claimedSpecials())
                .containsExactlyInAnyOrder(SpecialAction.ANNIHILATE, SpecialAction.CORRUPT);
        assertThat(action).isNotNull();
    }

    @Test
    @DisplayName("special outside the configured budget — never touches the budget repository")
    void validateNonBudgetedSpecialSkipsBudgetRepository() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.FORESIGHT, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.PROPHETS);
        given(playerState.isJammed()).willReturn(false);

        validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
        then(sealGameUsageRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("SEAL — claims era and game budgets together on acceptance")
    void validateSealClaimsEraAndGameBudgets() {

        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.SEAL, targetEventId, targetOutcomeId, null));

        given(playerState.faction()).willReturn(Faction.PROPHETS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.SEAL));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.empty());
        given(gameRules.sealMaxUsesPerGame()).willReturn(2);
        given(sealGameUsageRepository.countAcceptedSeals(GAME_ID, PLAYER_ID)).willReturn(0);

        var action = validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState);

        var eraCaptor = ArgumentCaptor.forClass(SpecialActionEraUsage.class);
        then(specialActionEraUsageRepository).should().save(eraCaptor.capture());
        assertThat(eraCaptor.getValue().claimedSpecials()).containsExactly(SpecialAction.SEAL);
        assertThat(action).isNotNull();
    }

    @Test
    @DisplayName("SEAL game budget exhausted — rejects before submitting and saves nothing")
    void validateSealGameBudgetExhaustedRejectsBeforeSubmitting() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                null,
                new RoundPlan.Special(SpecialAction.SEAL, UUID.randomUUID(), UUID.randomUUID(), null));

        given(playerState.faction()).willReturn(Faction.PROPHETS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.sealMaxUsesPerGame()).willReturn(2);
        given(sealGameUsageRepository.countAcceptedSeals(GAME_ID, PLAYER_ID)).willReturn(2);

        assertThatExceptionOfType(SealGameBudgetExhaustedException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
        then(specialActionEraUsageRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("budgeted SEAL rejected by later validation — spends neither budget")
    void validateSealRejectedByLaterValidationSpendsNothing() {
        // given a SEAL missing its target so action.validate() fails after both claims
        var plan = new RoundPlan(
                UUID.randomUUID(), PLAYER_ID, null, new RoundPlan.Special(SpecialAction.SEAL, null, null, null));

        given(playerState.faction()).willReturn(Faction.PROPHETS);
        given(playerState.isJammed()).willReturn(false);
        given(gameRules.onceEraBudgetedSpecials()).willReturn(EnumSet.of(SpecialAction.SEAL));
        given(specialActionEraUsageRepository.findByGameIdAndEraNumberAndPlayerId(GAME_ID, ERA, PLAYER_ID))
                .willReturn(Optional.empty());
        given(gameRules.sealMaxUsesPerGame()).willReturn(2);
        given(sealGameUsageRepository.countAcceptedSeals(GAME_ID, PLAYER_ID)).willReturn(0);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validateAndReserve(GAME_ID, ERA, ROUND, plan, playerState));
        then(specialActionEraUsageRepository).should(never()).save(any());
    }
}
