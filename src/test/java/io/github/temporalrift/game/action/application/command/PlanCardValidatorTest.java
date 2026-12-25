package io.github.temporalrift.game.action.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.domain.CardNotInHandException;
import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.actionround.UnknownActionTargetException;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.playerstate.PlayerStateNotFoundException;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

@ExtendWith(MockitoExtension.class)
@DisplayName("PlanCardValidator")
class PlanCardValidatorTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();
    static final UUID CARD_INSTANCE_ID = UUID.randomUUID();
    static final int ERA = 1;
    static final int ROUND = 1;

    @Mock
    PlayerState playerState;

    @Mock
    ActionTargetValidator actionTargetValidator;

    @Mock
    GameParticipantValidator gameParticipantValidator;

    @Mock
    StalledEventTargetLock stalledEventTargetLock;

    @Mock
    GameEraLimits eraLimits;

    @InjectMocks
    PlanCardValidator validator;

    @Test
    @DisplayName("card not in hand — propagates CardNotInHandException")
    void validateCardNotInHand() {

        given(playerState.hand()).willReturn(List.of());
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(CARD_INSTANCE_ID, null, null, null, null, null, null, null),
                null);

        assertThatExceptionOfType(CardNotInHandException.class)
                .isThrownBy(() -> validator.validate(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @ParameterizedTest
    @EnumSource(
            value = CardGrade.class,
            names = {"I", "II"})
    void validateFreshTraceTargetDoesNotConsumeCardOrRecordAction(CardGrade grade) {
        var targetEventId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(CARD_INSTANCE_ID, targetEventId, null, null, null, null, null, null),
                null);

        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.TRACE, grade)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, 2, targetEventId, null, null, null))
                .willReturn(Set.of(targetEventId));
        willThrow(InvalidActionTargetException.traceRequiresPrecedingRoundEvent())
                .given(actionTargetValidator)
                .validateTraceTargetInPrecedingRound(GAME_ID, 2, 1, CardType.TRACE, targetEventId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validate(GAME_ID, 2, 1, plan, playerState))
                .withMessageContaining("preceding action round");

        then(playerState).should(never()).removeCard(any());
    }

    @Test
    @DisplayName("resolves the submitted card's type from the player hand")
    void resolvesCardTypeFromHand() {

        var c1 = new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH);
        var c2 = new PlayerState.CardInstance(UUID.randomUUID(), CardType.JAM);

        given(playerState.hand()).willReturn(List.of(c1, c2));

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(c2.cardInstanceId(), null, null, null, null, null, null, null),
                null);

        var action = validator.validate(GAME_ID, ERA, ROUND, plan, playerState);

        assertThat(action)
                .isEqualTo(
                        new SubmittedAction.CardAction(PLAYER_ID, c2.cardInstanceId(), CardType.JAM, null, null, null));
    }

    @Test
    @DisplayName("forwards source outcome to submit")
    void forwardsSourceOutcomeToSubmit() {
        var cardInstanceId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(
                        cardInstanceId, targetEventId, null, sourceOutcomeId, targetOutcomeId, null, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.SWING)));

        var action = validator.validate(GAME_ID, ERA, ROUND, plan, playerState);

        assertThat(action)
                .isEqualTo(new SubmittedAction.CardAction(
                        PLAYER_ID, cardInstanceId, CardType.SWING, targetEventId, sourceOutcomeId, targetOutcomeId));
    }

    @Test
    @DisplayName("target does not belong to current game/era — propagates UnknownActionTargetException")
    void validateUnknownActionTargetPropagates() {

        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(
                        CARD_INSTANCE_ID, UUID.randomUUID(), null, null, UUID.randomUUID(), null, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.PUSH)));
        willThrow(new UnknownActionTargetException(plan.card().targetEventId()))
                .given(actionTargetValidator)
                .validateCardTargets(
                        GAME_ID,
                        ERA,
                        plan.card().targetEventId(),
                        null,
                        plan.card().sourceOutcomeId(),
                        plan.card().targetOutcomeId());

        assertThatExceptionOfType(UnknownActionTargetException.class)
                .isThrownBy(() -> validator.validate(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("forwards target player to submit")
    void forwardsTargetPlayerToSubmit() {
        var cardInstanceId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(cardInstanceId, null, null, null, null, targetPlayerId, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.JAM)));

        var action = validator.validate(GAME_ID, ERA, ROUND, plan, playerState);

        then(gameParticipantValidator).should().requireParticipant(GAME_ID, targetPlayerId);
        assertThat(action)
                .isEqualTo(new SubmittedAction.CardAction(
                        PLAYER_ID, cardInstanceId, CardType.JAM, CardGrade.I, null, null, null, targetPlayerId));
    }

    @Test
    @DisplayName("target player is not a participant in the game — propagates PlayerStateNotFoundException")
    void validateTargetPlayerNotParticipantPropagates() {
        var cardInstanceId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(cardInstanceId, null, null, null, null, targetPlayerId, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.JAM)));
        willThrow(new PlayerStateNotFoundException(GAME_ID, targetPlayerId))
                .given(gameParticipantValidator)
                .requireParticipant(GAME_ID, targetPlayerId);

        assertThatExceptionOfType(PlayerStateNotFoundException.class)
                .isThrownBy(() -> validator.validate(GAME_ID, ERA, ROUND, plan, playerState));
    }

    @Test
    @DisplayName("resolves SCAN grade and preserves the validated target list")
    void validateScanPreservesValidatedTargetList() {
        var event1 = UUID.randomUUID();
        var event2 = UUID.randomUUID();
        var event3 = UUID.randomUUID();
        var targets = List.of(event1, event3).stream().sorted().toList();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(CARD_INSTANCE_ID, null, targets, null, null, null, null, null),
                null);

        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.SCAN, CardGrade.II)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, ERA, null, targets, null, null))
                .willReturn(Set.of(event1, event2, event3));

        var action = validator.validate(GAME_ID, ERA, ROUND, plan, playerState);

        assertThat(action)
                .isEqualTo(new SubmittedAction.CardAction(
                        PLAYER_ID,
                        CARD_INSTANCE_ID,
                        CardType.SCAN,
                        CardGrade.II,
                        null,
                        targets,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    @Test
    @DisplayName("Nullify grade II — preserves both validated target players")
    void validateNullifyGradeTwoPreservesBothTargets() {
        var firstTarget = UUID.randomUUID();
        var secondTarget = UUID.randomUUID();
        var targets = List.of(firstTarget, secondTarget).stream().sorted().toList();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(
                        CARD_INSTANCE_ID,
                        null,
                        null,
                        null,
                        null,
                        null,
                        targets.stream()
                                .map(id -> new RoundPlan.SlotTarget(id, RoundPlan.Slot.CARD))
                                .toList(),
                        null),
                null);

        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.NULLIFY, CardGrade.II)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, ERA, null, null, null, null))
                .willReturn(Set.of());

        var action = validator.validate(GAME_ID, ERA, ROUND, plan, playerState);

        then(gameParticipantValidator).should().requireParticipants(GAME_ID, targets);
        assertThat(action)
                .isEqualTo(new SubmittedAction.CardAction(
                        PLAYER_ID,
                        CARD_INSTANCE_ID,
                        CardType.NULLIFY,
                        CardGrade.II,
                        null,
                        null,
                        null,
                        null,
                        null,
                        targets,
                        null));
    }

    @Test
    @DisplayName("final-era STALL — rejects without consuming the card or recording a submission")
    void validateFinalEraStallIsRejectedWithoutConsuming() {
        var targetEventId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(CARD_INSTANCE_ID, targetEventId, null, null, null, null, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.STALL)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, 5, targetEventId, null, null, null))
                .willReturn(Set.of(targetEventId));
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);

        assertThatExceptionOfType(CardNotEligibleForRoundException.class)
                .isThrownBy(() -> validator.validate(GAME_ID, 5, 1, plan, playerState))
                .withMessageContaining("STALL");

        then(playerState).should(never()).removeCard(any());
    }

    @Test
    @DisplayName("pre-final-era STALL — passes through to the round")
    void validatePreFinalEraStallIsAccepted() {
        var targetEventId = UUID.randomUUID();
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(CARD_INSTANCE_ID, targetEventId, null, null, null, null, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.STALL)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, 4, targetEventId, null, null, null))
                .willReturn(Set.of(targetEventId));
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);

        var action = validator.validate(GAME_ID, 4, 1, plan, playerState);

        assertThat(action).isNotNull();
    }

    @ParameterizedTest
    @EnumSource(
            value = CardType.class,
            names = {"PUSH", "SUPPRESS", "SWING", "COLLIDE", "STALL", "TRACE"})
    @DisplayName("stalled event target — rejects without consuming the card or recording a submission")
    void validateStalledEventTargetIsRejectedWithoutConsuming(CardType cardType) {
        var targetEventId = UUID.randomUUID();
        // SWING and COLLIDE require distinct source and target outcomes; every other scalar
        // event-targeting card carries no outcome coordinates.
        var sourceOutcomeId = (cardType == CardType.SWING || cardType == CardType.COLLIDE) ? UUID.randomUUID() : null;
        var targetOutcomeId = (cardType == CardType.SWING || cardType == CardType.COLLIDE) ? UUID.randomUUID() : null;
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(
                        CARD_INSTANCE_ID, targetEventId, null, sourceOutcomeId, targetOutcomeId, null, null, null),
                null);

        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, cardType)));
        given(actionTargetValidator.validateCardTargets(
                        GAME_ID, ERA, targetEventId, null, sourceOutcomeId, targetOutcomeId))
                .willReturn(Set.of(targetEventId));
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        willThrow(InvalidActionTargetException.stalledEventTarget(targetEventId))
                .given(stalledEventTargetLock)
                .requireEventNotStalled(GAME_ID, ERA, 2, targetEventId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> validator.validate(GAME_ID, ERA, 2, plan, playerState))
                .withMessageContaining(targetEventId.toString());

        then(playerState).should(never()).removeCard(any());
    }

    @Test
    @DisplayName("SCAN — does not consult the stalled-event lock")
    void validateScanDoesNotConsultStalledLock() {
        var event1 = UUID.randomUUID();
        var targets = List.of(event1);
        var plan = new RoundPlan(
                UUID.randomUUID(),
                PLAYER_ID,
                new RoundPlan.Card(CARD_INSTANCE_ID, null, targets, null, null, null, null, null),
                null);

        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.SCAN, CardGrade.I)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, ERA, null, targets, null, null))
                .willReturn(Set.of(event1));

        var action = validator.validate(GAME_ID, ERA, 2, plan, playerState);

        then(stalledEventTargetLock).shouldHaveNoInteractions();
        assertThat(action).isNotNull();
    }
}
