package io.github.temporalrift.game.action.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.application.port.in.SubmitRoundActionUseCase;
import io.github.temporalrift.game.action.domain.CardNotInHandException;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundClosedException;
import io.github.temporalrift.game.action.domain.actionround.CardNotEligibleForRoundException;
import io.github.temporalrift.game.action.domain.actionround.DuplicateSubmissionException;
import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.actionround.RoundNotFoundException;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.actionround.UnknownActionTargetException;
import io.github.temporalrift.game.action.domain.event.CardPlayed;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.playerstate.PlayerStateNotFoundException;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

@ExtendWith(MockitoExtension.class)
@DisplayName("PlayCardCommandHandler")
class PlayCardCommandHandlerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();
    static final UUID CARD_INSTANCE_ID = UUID.randomUUID();
    static final int ERA = 1;
    static final int ROUND = 1;

    @Mock
    ActionRoundRepository actionRoundRepository;

    @Mock
    PlayerStateRepository playerStateRepository;

    @Mock
    ActionEventPublisher actionEventPublisher;

    @Mock
    ActionRound round;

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

    @Spy
    Clock clock = Clock.systemUTC();

    @InjectMocks
    PlayCardCommandHandler handler;

    @Test
    @DisplayName("handle — happy path — saves round and player state, publishes card played, returns result")
    void handleHappyPath() {
        // given
        var cardInstanceId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, cardInstanceId, UUID.randomUUID(), null, UUID.randomUUID(), null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.PUSH)));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        // when
        var result = handler.handle(command);

        // then
        then(actionRoundRepository).should().save(round);
        then(playerStateRepository).should().save(playerState);
        then(actionEventPublisher).should().publish(any());
        then(actionEventPublisher).should().publishInternally(any());
        assertThat(result.gameId()).isEqualTo(GAME_ID);
        assertThat(result.eraNumber()).isEqualTo(ERA);
        assertThat(result.roundNumber()).isEqualTo(ROUND);
        assertThat(result.playerId()).isEqualTo(PLAYER_ID);
        assertThat(result.roundClosed()).isFalse();
    }

    @Test
    @DisplayName("handle — jammed player can still submit an otherwise-valid card")
    void handleJammedPlayerCanStillSubmitCard() {
        var cardInstanceId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, cardInstanceId, UUID.randomUUID(), null, UUID.randomUUID(), null);
        var jammedPlayer = new PlayerState(UUID.randomUUID(), GAME_ID, PLAYER_ID);
        jammedPlayer.dealCard(new PlayerState.CardInstance(cardInstanceId, CardType.PUSH), 7);
        jammedPlayer.applyJam();
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(jammedPlayer));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        var result = handler.handle(command);

        then(round).should().submit(any(SubmittedAction.CardAction.class));
        then(playerStateRepository).should().save(jammedPlayer);
        assertThat(jammedPlayer.isJammed()).isTrue();
        assertThat(result.roundClosed()).isFalse();
    }

    @Test
    @DisplayName("handle — all players submitted — does not close directly and returns roundClosed true")
    void handleAllSubmittedDoesNotCloseDirectly() {
        // given
        var cardInstanceId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, cardInstanceId, null, null, null, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.PUSH)));
        given(round.submit(any())).willReturn(true);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        // when
        var result = handler.handle(command);

        // then
        then(round).should(never()).close(any());
        assertThat(result.roundClosed()).isTrue();
    }

    @Test
    @DisplayName("handle — round not found — throws RoundNotFoundException")
    void handleRoundNotFound() {
        // given
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.empty());
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, UUID.randomUUID(), null, null, null, null);

        // when / then
        assertThatExceptionOfType(RoundNotFoundException.class).isThrownBy(() -> handler.handle(command));
    }

    @Test
    @DisplayName("handle — player state not found — throws PlayerStateNotFoundException")
    void handlePlayerStateNotFound() {
        // given
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.empty());
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, UUID.randomUUID(), null, null, null, null);

        // when / then
        assertThatExceptionOfType(PlayerStateNotFoundException.class).isThrownBy(() -> handler.handle(command));
    }

    @Test
    @DisplayName("handle — round is closed — propagates ActionRoundClosedException")
    void handleRoundClosed() {
        // given
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.PUSH)));
        willThrow(new ActionRoundClosedException()).given(round).submit(any());
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, null, null, null);

        // when / then
        assertThatExceptionOfType(ActionRoundClosedException.class).isThrownBy(() -> handler.handle(command));
    }

    @Test
    @DisplayName("handle — card not in hand — propagates CardNotInHandException")
    void handleCardNotInHand() {
        // given
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of());
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, null, null, null);

        // when / then
        assertThatExceptionOfType(CardNotInHandException.class).isThrownBy(() -> handler.handle(command));
        then(round).should(never()).submit(any());
    }

    @Test
    @DisplayName("handle — player already submitted — propagates DuplicateSubmissionException")
    void handleDuplicateSubmission() {
        // given
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.PUSH)));
        willThrow(new DuplicateSubmissionException(PLAYER_ID)).given(round).submit(any());
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, null, null, null);

        // when / then
        assertThatExceptionOfType(DuplicateSubmissionException.class).isThrownBy(() -> handler.handle(command));
    }

    @Test
    @DisplayName("handle — card not eligible for this round — propagates without consuming the player's action")
    void handleCardNotEligibleForRoundDoesNotConsumeAction() {
        // given
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.TRACE)));
        willThrow(new CardNotEligibleForRoundException(CardType.TRACE, ERA, ROUND))
                .given(round)
                .submit(any());
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, null, null, null);

        // when / then
        assertThatExceptionOfType(CardNotEligibleForRoundException.class).isThrownBy(() -> handler.handle(command));
        then(playerState).should(never()).removeCard(any());
        then(actionRoundRepository).should(never()).save(any());
        then(playerStateRepository).should(never()).save(any());
    }

    @ParameterizedTest
    @EnumSource(
            value = CardGrade.class,
            names = {"I", "II"})
    void handleFreshTraceTargetDoesNotConsumeCardOrRecordAction(CardGrade grade) {
        var targetEventId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, 2, 1, PLAYER_ID, CARD_INSTANCE_ID, targetEventId, null, null, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, 2, 1))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.TRACE, grade)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, 2, targetEventId, null, null, null))
                .willReturn(Set.of(targetEventId));
        willThrow(InvalidActionTargetException.traceRequiresPrecedingRoundEvent())
                .given(actionTargetValidator)
                .validateTraceTargetInPrecedingRound(GAME_ID, 2, 1, CardType.TRACE, targetEventId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> handler.handle(command))
                .withMessageContaining("preceding action round");

        then(round).should(never()).submit(any());
        then(playerState).should(never()).removeCard(any());
        then(actionRoundRepository).should(never()).save(any());
        then(playerStateRepository).should(never()).save(any());
        then(actionEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("handle — resolves the submitted card's type from the player hand")
    void handleResolvesCardTypeFromHand() {
        // given
        var c1 = new PlayerState.CardInstance(UUID.randomUUID(), CardType.PUSH);
        var c2 = new PlayerState.CardInstance(UUID.randomUUID(), CardType.JAM);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(c1, c2));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, c2.cardInstanceId(), null, null, null, null);

        // when
        handler.handle(command);

        // then
        then(round)
                .should()
                .submit(eq(new SubmittedAction.CardAction(
                        PLAYER_ID, c2.cardInstanceId(), CardType.JAM, null, null, null)));
    }

    @Test
    @DisplayName("handle — forwards source outcome to submit")
    void handleForwardsSourceOutcomeToSubmit() {
        var cardInstanceId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, cardInstanceId, targetEventId, sourceOutcomeId, targetOutcomeId, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.SWING)));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        handler.handle(command);

        then(round)
                .should()
                .submit(eq(new SubmittedAction.CardAction(
                        PLAYER_ID, cardInstanceId, CardType.SWING, targetEventId, sourceOutcomeId, targetOutcomeId)));
    }

    @Test
    @DisplayName("handle — target does not belong to current game/era — propagates UnknownActionTargetException")
    void handleUnknownActionTargetPropagates() {
        // given
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, UUID.randomUUID(), null, UUID.randomUUID(), null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.PUSH)));
        willThrow(new UnknownActionTargetException(command.targetEventId()))
                .given(actionTargetValidator)
                .validateCardTargets(
                        GAME_ID,
                        ERA,
                        command.targetEventId(),
                        null,
                        command.sourceOutcomeId(),
                        command.targetOutcomeId());

        // when / then
        assertThatExceptionOfType(UnknownActionTargetException.class).isThrownBy(() -> handler.handle(command));
        then(round).should(never()).submit(any());
        then(actionRoundRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("handle — forwards target player to submit")
    void handleForwardsTargetPlayerToSubmit() {
        var cardInstanceId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, cardInstanceId, null, null, null, targetPlayerId);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.JAM)));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        handler.handle(command);

        then(gameParticipantValidator).should().requireParticipant(GAME_ID, targetPlayerId);
        then(round)
                .should()
                .submit(eq(new SubmittedAction.CardAction(
                        PLAYER_ID, cardInstanceId, CardType.JAM, CardGrade.I, null, null, null, targetPlayerId)));
    }

    @Test
    @DisplayName("handle — target player is not a participant in the game — propagates PlayerStateNotFoundException")
    void handleTargetPlayerNotParticipantPropagates() {
        var cardInstanceId = UUID.randomUUID();
        var targetPlayerId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, cardInstanceId, null, null, null, targetPlayerId);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(cardInstanceId, CardType.JAM)));
        willThrow(new PlayerStateNotFoundException(GAME_ID, targetPlayerId))
                .given(gameParticipantValidator)
                .requireParticipant(GAME_ID, targetPlayerId);

        assertThatExceptionOfType(PlayerStateNotFoundException.class).isThrownBy(() -> handler.handle(command));
        then(round).should(never()).submit(any());
    }

    @Test
    @DisplayName("handle — resolves SCAN grade and preserves the validated target list")
    void handleScanPreservesValidatedTargetList() {
        var event1 = UUID.randomUUID();
        var event2 = UUID.randomUUID();
        var event3 = UUID.randomUUID();
        var targets = List.of(event1, event3);
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, targets, null, null, null, null, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.SCAN, CardGrade.II)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, ERA, null, targets, null, null))
                .willReturn(Set.of(event1, event2, event3));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        handler.handle(command);

        then(round)
                .should()
                .submit(eq(new SubmittedAction.CardAction(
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
                        null)));
    }

    @Test
    @DisplayName("handle — Nullify grade II — preserves both validated target players")
    void handleNullifyGradeTwoPreservesBothTargets() {
        var firstTarget = UUID.randomUUID();
        var secondTarget = UUID.randomUUID();
        var targets = List.of(firstTarget, secondTarget);
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, null, null, null, null, targets, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, ROUND))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.NULLIFY, CardGrade.II)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, ERA, null, null, null, null))
                .willReturn(Set.of());
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        handler.handle(command);

        then(gameParticipantValidator).should().requireParticipants(GAME_ID, targets);
        then(round)
                .should()
                .submit(eq(new SubmittedAction.CardAction(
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
                        null)));
    }

    @Test
    @DisplayName("Command — targetPlayerIds containing a null element — rejects it instead of NPE-ing on copy")
    void commandRejectsNullElementInTargetPlayerIds() {
        var targets = Arrays.asList(UUID.randomUUID(), null);

        assertThatExceptionOfType(UnknownActionTargetException.class)
                .isThrownBy(() -> new SubmitRoundActionUseCase.PlayCard(
                        GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, null, null, null, null, targets, null));
    }

    @Test
    @DisplayName("Command — targetEventIds containing a null element — rejects it instead of NPE-ing on copy")
    void commandRejectsNullElementInTargetEventIds() {
        var targets = Arrays.asList(UUID.randomUUID(), null);

        assertThatExceptionOfType(UnknownActionTargetException.class)
                .isThrownBy(() -> new SubmitRoundActionUseCase.PlayCard(
                        GAME_ID, ERA, ROUND, PLAYER_ID, CARD_INSTANCE_ID, null, targets, null, null, null, null, null));
    }

    @Test
    @DisplayName("handle — final-era STALL — rejects without consuming the card or recording a submission")
    void handleFinalEraStallIsRejectedWithoutConsuming() {
        var targetEventId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, 5, 1, PLAYER_ID, CARD_INSTANCE_ID, targetEventId, null, null, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, 5, 1))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.STALL)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, 5, targetEventId, null, null, null))
                .willReturn(Set.of(targetEventId));
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);

        assertThatExceptionOfType(CardNotEligibleForRoundException.class)
                .isThrownBy(() -> handler.handle(command))
                .withMessageContaining("STALL");

        then(round).should(never()).submit(any());
        then(playerState).should(never()).removeCard(any());
        then(actionRoundRepository).should(never()).save(any());
        then(playerStateRepository).should(never()).save(any());
        then(actionEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("handle — pre-final-era STALL — passes through to the round")
    void handlePreFinalEraStallIsAccepted() {
        var targetEventId = UUID.randomUUID();
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, 4, 1, PLAYER_ID, CARD_INSTANCE_ID, targetEventId, null, null, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, 4, 1))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.STALL)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, 4, targetEventId, null, null, null))
                .willReturn(Set.of(targetEventId));
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        handler.handle(command);

        then(round).should().submit(any(SubmittedAction.CardAction.class));
    }

    @ParameterizedTest
    @EnumSource(
            value = CardType.class,
            names = {"PUSH", "SUPPRESS", "SWING", "COLLIDE", "STALL", "TRACE"})
    @DisplayName("handle — stalled event target — rejects without consuming the card or recording a submission")
    void handleStalledEventTargetIsRejectedWithoutConsuming(CardType cardType) {
        var targetEventId = UUID.randomUUID();
        // SWING and COLLIDE require distinct source and target outcomes; every other scalar
        // event-targeting card carries no outcome coordinates.
        var sourceOutcomeId = (cardType == CardType.SWING || cardType == CardType.COLLIDE) ? UUID.randomUUID() : null;
        var targetOutcomeId = (cardType == CardType.SWING || cardType == CardType.COLLIDE) ? UUID.randomUUID() : null;
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID,
                ERA,
                2,
                PLAYER_ID,
                CARD_INSTANCE_ID,
                targetEventId,
                null,
                sourceOutcomeId,
                targetOutcomeId,
                null,
                null,
                null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, 2))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand()).willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, cardType)));
        given(actionTargetValidator.validateCardTargets(
                        GAME_ID, ERA, targetEventId, null, sourceOutcomeId, targetOutcomeId))
                .willReturn(Set.of(targetEventId));
        given(eraLimits.maxEras(GAME_ID)).willReturn(5);
        willThrow(InvalidActionTargetException.stalledEventTarget(targetEventId))
                .given(stalledEventTargetLock)
                .requireEventNotStalled(GAME_ID, ERA, 2, targetEventId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> handler.handle(command))
                .withMessageContaining(targetEventId.toString());

        then(round).should(never()).submit(any());
        then(playerState).should(never()).removeCard(any());
        then(actionRoundRepository).should(never()).save(any());
        then(playerStateRepository).should(never()).save(any());
        then(actionEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("handle — SCAN — does not consult the stalled-event lock")
    void handleScanDoesNotConsultStalledLock() {
        var event1 = UUID.randomUUID();
        var targets = List.of(event1);
        var command = new SubmitRoundActionUseCase.PlayCard(
                GAME_ID, ERA, 2, PLAYER_ID, CARD_INSTANCE_ID, null, targets, null, null, null, null, null);
        given(actionRoundRepository.findByGameIdAndEraNumberAndRoundNumberWithLock(GAME_ID, ERA, 2))
                .willReturn(Optional.of(round));
        given(playerStateRepository.findByGameIdAndPlayerId(GAME_ID, PLAYER_ID)).willReturn(Optional.of(playerState));
        given(playerState.hand())
                .willReturn(List.of(new PlayerState.CardInstance(CARD_INSTANCE_ID, CardType.SCAN, CardGrade.I)));
        given(actionTargetValidator.validateCardTargets(GAME_ID, ERA, null, targets, null, null))
                .willReturn(Set.of(event1));
        given(round.submit(any())).willReturn(false);
        given(round.id()).willReturn(UUID.randomUUID());
        given(round.gameId()).willReturn(GAME_ID);
        given(round.pullEvents()).willReturn(List.of(cardPlayedEvent()));

        handler.handle(command);

        then(stalledEventTargetLock).shouldHaveNoInteractions();
        then(round).should().submit(any(SubmittedAction.CardAction.class));
    }

    private static CardPlayed cardPlayedEvent() {
        return new CardPlayed(
                GAME_ID, ERA, ROUND, PLAYER_ID, UUID.randomUUID(), CardType.PUSH, UUID.randomUUID(), null, null, null);
    }
}
