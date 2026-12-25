package io.github.temporalrift.game.action.domain.actionround;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.InstanceOfAssertFactories.type;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.action.domain.event.ActionRoundStarted;
import io.github.temporalrift.game.action.domain.event.PlayerSkipped;
import io.github.temporalrift.game.action.domain.event.RoundPlanAccepted;
import io.github.temporalrift.game.action.domain.event.RoundResolutionRequested;
import io.github.temporalrift.game.shared.domain.event.ActionRoundClosed;
import io.github.temporalrift.game.shared.domain.event.ForesightDeclared;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

@DisplayName("ActionRound")
class ActionRoundTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final int ERA = 1;
    static final int ROUND = 1;
    static final int TIMER_SECONDS = 60;
    static final UUID PLAYER_A = UUID.randomUUID();
    static final UUID PLAYER_B = UUID.randomUUID();

    ActionRound openRound(List<UUID> players) {
        return new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(GAME_ID, ERA, ROUND, TIMER_SECONDS, RoundPlans.DEADLINE),
                players);
    }

    static SubmittedAction.CardAction card(UUID playerId, CardType cardType) {
        return new SubmittedAction.CardAction(
                playerId,
                UUID.randomUUID(),
                cardType,
                UUID.randomUUID(),
                null,
                cardType == CardType.PUSH || cardType == CardType.SUPPRESS ? UUID.randomUUID() : null);
    }

    static SubmittedAction.CardAction card(
            UUID playerId,
            UUID cardInstanceId,
            CardType cardType,
            UUID targetEventId,
            UUID sourceOutcomeId,
            UUID targetOutcomeId) {
        return new SubmittedAction.CardAction(
                playerId, cardInstanceId, cardType, targetEventId, sourceOutcomeId, targetOutcomeId);
    }

    static SubmittedAction.SpecialActionSubmission special(
            UUID playerId,
            Faction faction,
            SpecialAction specialAction,
            UUID targetEventId,
            UUID targetOutcomeId,
            UUID targetPlayerId) {
        return new SubmittedAction.SpecialActionSubmission(
                playerId, faction, specialAction, null, null, targetEventId, targetOutcomeId, targetPlayerId);
    }

    static SubmittedAction.CardAction nullify(UUID playerId, UUID targetPlayerId) {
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

    @Test
    @DisplayName("constructor registers ActionRoundStarted with correct fields")
    void constructorRegistersActionRoundStarted() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));

        // when
        var events = round.pullEvents();

        // then
        assertThat(events).singleElement().isInstanceOf(ActionRoundStarted.class);
        var e = (ActionRoundStarted) events.getFirst();
        assertThat(e.gameId()).isEqualTo(GAME_ID);
        assertThat(e.timerSeconds()).isEqualTo(TIMER_SECONDS);
        assertThat(e.pendingPlayerIds()).containsExactly(PLAYER_A, PLAYER_B);
    }

    @Test
    @DisplayName("A declaration occupies the special slot and leaves the card decision pending")
    void constructorWithInitialSubmittedActionsReplaysDeclarations() {
        // given
        var declaration =
                special(PLAYER_A, Faction.ACTIVISTS, SpecialAction.RALLY, UUID.randomUUID(), UUID.randomUUID(), null);

        // when
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(GAME_ID, ERA, ROUND, TIMER_SECONDS, RoundPlans.DEADLINE),
                new ActionRoundParticipants(List.of(PLAYER_A, PLAYER_B), List.of(declaration)));

        // then
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A, PLAYER_B);
        assertThat(round.submittedActions()).containsExactly(declaration);
        assertThat(round.pullEvents()).singleElement().isInstanceOf(ActionRoundStarted.class);
        RoundPlans.pass(round, PLAYER_A);
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_B);
        assertThat(round.passedPlayerIds()).isEmpty();
        assertThat(round.submittedActions()).containsExactly(declaration);
    }

    @Test
    @DisplayName("reconstitute does not register any events")
    void reconstituteRegistersNoEvents() {
        // when
        var round = ActionRound.reconstitute(
                UUID.randomUUID(),
                new ActionRoundConfig(GAME_ID, ERA, ROUND, TIMER_SECONDS, RoundPlans.DEADLINE),
                new ActionRound.PersistedState(
                        RoundStatus.OPEN, null, List.of(PLAYER_A), List.of(), List.of(), List.of()));

        // then
        assertThat(round.pullEvents()).isEmpty();
        assertThat(round.timerSeconds()).isEqualTo(TIMER_SECONDS);
        assertThat(round.closedReason()).isNull();
    }

    @Test
    @DisplayName("Locking a card removes only its owner from pending")
    void submitCardRemovesPlayerAndRegistersEvent() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();

        // when
        RoundPlans.accept(round, card(PLAYER_A, cardId, CardType.PUSH, UUID.randomUUID(), null, UUID.randomUUID()));

        // then
        assertThat(round.pendingPlayerIds()).doesNotContain(PLAYER_A).contains(PLAYER_B);
        assertThat(round.acceptedPlans().getFirst().card().cardInstanceId()).isEqualTo(cardId);
    }

    @Test
    @DisplayName("submit — CardAction Swing preserves source and destination outcomes")
    void submitCardSwingPreservesSourceAndDestinationOutcomes() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();

        // when
        RoundPlans.accept(round, card(PLAYER_A, cardId, CardType.SWING, eventId, sourceOutcomeId, targetOutcomeId));

        // then
        assertThat(round.submittedActions())
                .singleElement()
                .isInstanceOfSatisfying(SubmittedAction.CardAction.class, c -> {
                    assertThat(c.sourceOutcomeId()).isEqualTo(sourceOutcomeId);
                    assertThat(c.targetOutcomeId()).isEqualTo(targetOutcomeId);
                });
        assertThat(round.acceptedPlans().getFirst().card().targetEventId()).isEqualTo(eventId);
    }

    @Test
    @DisplayName("submit — CardAction Swing without source outcome — throws InvalidActionTargetException")
    void submitCardSwingWithoutSourceOutcomeThrows() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var action = card(PLAYER_A, cardId, CardType.SWING, targetEventId, null, targetOutcomeId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — CardAction Swing without target outcome — throws InvalidActionTargetException")
    void submitCardSwingWithoutTargetOutcomeThrows() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var action = card(PLAYER_A, cardId, CardType.SWING, targetEventId, sourceOutcomeId, null);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — CardAction Swing with same source and target outcome — throws InvalidActionTargetException")
    void submitCardSwingWithSameSourceAndTargetOutcomeThrows() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();
        var action = card(PLAYER_A, cardId, CardType.SWING, targetEventId, outcomeId, outcomeId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — CardAction Collide without source outcome — throws InvalidActionTargetException")
    void submitCardCollideWithoutSourceOutcomeThrows() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var action = card(PLAYER_A, cardId, CardType.COLLIDE, targetEventId, null, targetOutcomeId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — CardAction Collide without target outcome — throws InvalidActionTargetException")
    void submitCardCollideWithoutTargetOutcomeThrows() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var action = card(PLAYER_A, cardId, CardType.COLLIDE, targetEventId, sourceOutcomeId, null);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName(
            "submit — CardAction Collide with same source and target outcome — throws InvalidActionTargetException")
    void submitCardCollideWithSameSourceAndTargetOutcomeThrows() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();
        var action = card(PLAYER_A, cardId, CardType.COLLIDE, targetEventId, outcomeId, outcomeId);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — round is CLOSED — throws RoundPlanConflictException")
    void submitOnClosedRoundThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.close("ALL_SUBMITTED");
        var action = card(PLAYER_A, CardType.PUSH);

        // when / then
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — round is CLOSING — throws RoundPlanConflictException")
    void submitOnClosingRoundThrows() {
        // given
        var round = ActionRound.reconstitute(
                UUID.randomUUID(),
                new ActionRoundConfig(GAME_ID, ERA, ROUND, TIMER_SECONDS, RoundPlans.DEADLINE),
                new ActionRound.PersistedState(
                        RoundStatus.CLOSING, "TIMER_EXPIRED", List.of(PLAYER_A), List.of(), List.of(), List.of()));
        var action = card(PLAYER_A, CardType.PUSH);

        // when / then
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — player already submitted — throws RoundPlanConflictException")
    void submitDuplicateSubmissionThrows() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        RoundPlans.accept(round, card(PLAYER_A, CardType.PUSH));
        var action = card(PLAYER_A, CardType.SUPPRESS);

        // when / then
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — player not pending in this round — throws RoundPlanConflictException")
    void submitUnknownPlayerThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = card(PLAYER_B, CardType.PUSH);

        // when / then
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.accept(round, action));
    }

    @Test
    @DisplayName("submit — TRACE in Era 1 Round 1 — throws CardNotEligibleForRoundException, does not consume "
            + "the player's action")
    void submitTraceInFirstRoundOfGameThrows() {
        // given — openRound() uses ERA=1, ROUND=1
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = card(PLAYER_A, CardType.TRACE);

        // when / then
        assertThatExceptionOfType(CardNotEligibleForRoundException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("Locking a special leaves the other player pending")
    void submitSpecialHappyPath() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();

        // when
        RoundPlans.accept(
                round,
                special(PLAYER_A, Faction.PROPHETS, SpecialAction.SEAL, UUID.randomUUID(), UUID.randomUUID(), null));

        // then
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_B);
    }

    @Test
    @DisplayName("submit — RALLY — throws DeclarationSpecialActionRequiredException")
    void submitSpecialRallyThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.ACTIVISTS, SpecialAction.RALLY, null, null, null);

        // when / then
        assertThatExceptionOfType(DeclarationSpecialActionRequiredException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — MOMENTUM — throws DeclarationSpecialActionRequiredException")
    void submitSpecialMomentumThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.ACTIVISTS, SpecialAction.MOMENTUM, null, null, null);

        // when / then
        assertThatExceptionOfType(DeclarationSpecialActionRequiredException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — FORESIGHT without a target — throws InvalidActionTargetException")
    void submitSpecialForesightWithoutTargetThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.PROPHETS, SpecialAction.FORESIGHT, null, null, null);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — REWRITE without a target — throws InvalidActionTargetException")
    void submitSpecialRewriteWithoutTargetThrows() {
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.REVISIONISTS, SpecialAction.REWRITE, null, null, null);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
    }

    @Test
    @DisplayName("submit — SEAL without a target — throws InvalidActionTargetException")
    void submitSpecialSealWithoutTargetThrows() {
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.PROPHETS, SpecialAction.SEAL, null, null, null);

        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
    }

    @Test
    @DisplayName("submit — MIMIC with a target — registers private special action")
    void submitSpecialMimicWithTargetRegistersSpecialAction() {
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();

        RoundPlans.accept(
                round, special(PLAYER_A, Faction.REVISIONISTS, SpecialAction.MIMIC, eventId, outcomeId, null));

        var played = round.acceptedPlans().getFirst().special();
        assertThat(played).satisfies(choice -> {
            assertThat(choice.specialAction()).isEqualTo(SpecialAction.MIMIC);
            assertThat(choice.targetEventId()).isEqualTo(eventId);
            assertThat(choice.targetOutcomeId()).isEqualTo(outcomeId);
        });
    }

    @Test
    @DisplayName("submit — ANNIHILATE without a targetOutcomeId — throws InvalidActionTargetException")
    void submitSpecialAnnihilateWithoutTargetOutcomeThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var targetEventId = UUID.randomUUID();
        var action = special(PLAYER_A, Faction.ERASERS, SpecialAction.ANNIHILATE, targetEventId, null, null);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("close — live FORESIGHT with a target — registers ForesightDeclared")
    void closeLiveForesightWithTargetRegistersForesightDeclared() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();

        // when
        RoundPlans.accept(
                round, special(PLAYER_A, Faction.PROPHETS, SpecialAction.FORESIGHT, eventId, outcomeId, null));
        round.pullEvents();
        round.close("ALL_SUBMITTED");

        // then
        var events = round.pullEvents();
        assertThat(events)
                .hasExactlyElementsOfTypes(
                        RoundResolutionRequested.class, ForesightDeclared.class, ActionRoundClosed.class);
        assertThat(events.get(1)).isInstanceOfSatisfying(ForesightDeclared.class, declared -> {
            assertThat(declared.gameId()).isEqualTo(GAME_ID);
            assertThat(declared.eraNumber()).isEqualTo(ERA);
            assertThat(declared.roundNumber()).isEqualTo(ROUND);
            assertThat(declared.eventId()).isEqualTo(eventId);
            assertThat(declared.outcomeId()).isEqualTo(outcomeId);
            assertThat(declared.playerId()).isEqualTo(PLAYER_A);
        });
    }

    @Test
    @DisplayName("close — live ANNIHILATE registers no scoring fact; timeline confirms its effect")
    void closeLiveAnnihilateRegistersNoScoringFact() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();

        // when
        RoundPlans.accept(
                round,
                special(
                        PLAYER_A,
                        Faction.ERASERS,
                        SpecialAction.ANNIHILATE,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        null));
        round.pullEvents();
        round.close("ALL_SUBMITTED");

        // then
        assertThat(round.pullEvents())
                .hasExactlyElementsOfTypes(RoundResolutionRequested.class, ActionRoundClosed.class);
    }

    @Test
    @DisplayName("close — NULLIFY cancels FORESIGHT's immediate scoring fact")
    void closeNullifiedForesightDoesNotRegisterScoringFact() {
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        RoundPlans.accept(
                round,
                special(
                        PLAYER_A,
                        Faction.PROPHETS,
                        SpecialAction.FORESIGHT,
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        null));
        RoundPlans.accept(round, nullify(PLAYER_B, PLAYER_A));
        round.pullEvents();

        round.close("ALL_SUBMITTED");

        var events = round.pullEvents();
        assertThat(events).hasExactlyElementsOfTypes(RoundResolutionRequested.class, ActionRoundClosed.class);
    }

    @Test
    @DisplayName("submit — FULFILLMENT without a targetEventId — throws InvalidActionTargetException")
    void submitSpecialFulfillmentWithoutTargetThrows() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.PROPHETS, SpecialAction.FULFILLMENT, null, null, null);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — FULFILLMENT with a targetEventId — locks the special")
    void submitSpecialFulfillmentWithTargetRegistersSpecialActionOnly() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        var eventId = UUID.randomUUID();

        // when
        RoundPlans.accept(round, special(PLAYER_A, Faction.PROPHETS, SpecialAction.FULFILLMENT, eventId, null, null));

        // then
        var played = round.acceptedPlans().getFirst().special();
        assertThat(played).satisfies(choice -> {
            assertThat(choice.specialAction()).isEqualTo(SpecialAction.FULFILLMENT);
            assertThat(choice.targetEventId()).isEqualTo(eventId);
        });
    }

    @Test
    @DisplayName("submit — CORRUPT without a targetPlayerId — throws InvalidActionTargetException")
    void submitSpecialCorruptWithoutTargetPlayerThrows() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.ERASERS, SpecialAction.CORRUPT, null, null, null);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A, PLAYER_B);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — CORRUPT carrying a targetEventId — throws InvalidActionTargetException")
    void submitSpecialCorruptCarryingTargetEventThrows() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.ERASERS, SpecialAction.CORRUPT, UUID.randomUUID(), null, PLAYER_B);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A, PLAYER_B);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — CORRUPT carrying a targetOutcomeId — throws InvalidActionTargetException")
    void submitSpecialCorruptCarryingTargetOutcomeThrows() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.ERASERS, SpecialAction.CORRUPT, null, UUID.randomUUID(), PLAYER_B);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A, PLAYER_B);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — CORRUPT targeting self — throws InvalidActionTargetException")
    void submitSpecialCorruptTargetingSelfThrows() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        var action = special(PLAYER_A, Faction.ERASERS, SpecialAction.CORRUPT, null, null, PLAYER_A);

        // when / then
        assertThatExceptionOfType(InvalidActionTargetException.class)
                .isThrownBy(() -> RoundPlans.accept(round, action));
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_A, PLAYER_B);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("submit — CORRUPT targeting a valid opponent — locks the special")
    void submitSpecialCorruptWithValidTargetRegistersSpecialActionOnly() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();

        // when
        RoundPlans.accept(round, special(PLAYER_A, Faction.ERASERS, SpecialAction.CORRUPT, null, null, PLAYER_B));

        // then
        var played = round.acceptedPlans().getFirst().special();
        assertThat(played).satisfies(choice -> {
            assertThat(choice.specialAction()).isEqualTo(SpecialAction.CORRUPT);
            assertThat(choice.targetPlayerId()).isEqualTo(PLAYER_B);
        });
    }

    @Test
    @DisplayName(
            "close ALL_SUBMITTED — no pending players — registers ActionRoundClosed, returns Closed with empty skipped")
    void closeAllSubmittedRegistersClosedEvent() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.pullEvents();
        RoundPlans.accept(round, card(PLAYER_A, CardType.PUSH));
        round.pullEvents();

        // when
        var outcome = round.close("ALL_SUBMITTED");

        // then
        assertThat(outcome).isInstanceOf(CloseOutcome.Closed.class);
        assertThat(((CloseOutcome.Closed) outcome).skippedPlayerIds()).isEmpty();
        assertThat(round.status()).isEqualTo(RoundStatus.CLOSED);
        assertThat(round.closedReason()).isEqualTo("ALL_SUBMITTED");
        var events = round.pullEvents();
        assertThat(events).hasExactlyElementsOfTypes(RoundResolutionRequested.class, ActionRoundClosed.class);
        assertThat(((ActionRoundClosed) events.getLast()).closedReason()).isEqualTo("ALL_SUBMITTED");
        assertThat(((ActionRoundClosed) events.getLast()).totalActions()).isEqualTo(1);
    }

    @Test
    @DisplayName("close TIMER_EXPIRED — one player did not submit — registers PlayerSkipped then ActionRoundClosed")
    void closeTimerExpiredRegistersSkippedAndClosed() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();
        RoundPlans.accept(round, card(PLAYER_A, CardType.PUSH));
        round.pullEvents();

        // when
        var outcome = round.close("TIMER_EXPIRED");

        // then
        assertThat(((CloseOutcome.Closed) outcome).skippedPlayerIds()).containsExactly(PLAYER_B);
        var events = round.pullEvents();
        assertThat(events).hasSize(3);
        assertThat(events.get(0)).isInstanceOf(PlayerSkipped.class);
        assertThat(((PlayerSkipped) events.get(0)).playerId()).isEqualTo(PLAYER_B);
        assertThat(((PlayerSkipped) events.get(0)).reason()).isEqualTo("TIMER_EXPIRED");
        assertThat(events.get(1)).isInstanceOf(RoundResolutionRequested.class);
        assertThat(events.get(2)).isInstanceOf(ActionRoundClosed.class);
    }

    @Test
    @DisplayName("close with a non-timer reason — PlayerSkipped carries that reason, not a hardcoded one")
    void closeWithOtherReasonRegistersSkippedWithThatReason() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();

        // when
        round.close("HOST_ABORTED");

        // then
        var events = round.pullEvents();
        assertThat(events)
                .filteredOn(PlayerSkipped.class::isInstance)
                .hasSize(2)
                .allSatisfy(
                        event -> assertThat(((PlayerSkipped) event).reason()).isEqualTo("HOST_ABORTED"));
    }

    @Test
    @DisplayName("close — round already CLOSING — returns AlreadyClosing and registers no new events")
    void closeAlreadyClosingReturnsAlreadyClosing() {
        // given
        var round = openRound(List.of(PLAYER_A));
        round.close("TIMER_EXPIRED");
        round.pullEvents();

        // when
        var outcome = round.close("TIMER_EXPIRED");

        // then
        assertThat(outcome).isInstanceOf(CloseOutcome.AlreadyClosing.class);
        assertThat(round.pullEvents()).isEmpty();
    }

    @Test
    @DisplayName("An empty plan records readiness without an action")
    void passConsumesSlotWithoutRecordingAnAction() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.pullEvents();

        // when
        RoundPlans.pass(round, PLAYER_A);

        // then
        assertThat(round.pendingPlayerIds()).containsExactly(PLAYER_B);
        assertThat(round.passedPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.submittedActions()).isEmpty();
        assertThat(round.pullEvents()).contains(new RoundPlanAccepted(GAME_ID, ERA, ROUND, PLAYER_A));
    }

    @Test
    @DisplayName("pass — by the last pending player — reports every slot consumed so the round can close early")
    void passByLastPendingPlayerReportsAllSubmitted() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        RoundPlans.accept(round, card(PLAYER_A, CardType.PUSH));

        // when / then
        RoundPlans.pass(round, PLAYER_B);
        assertThat(round.pendingPlayerIds()).isEmpty();
    }

    @Test
    @DisplayName("pass — after the player submitted or passed — is rejected as a duplicate, and so is a later submit")
    void passRejectsDuplicates() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        RoundPlans.accept(round, card(PLAYER_A, CardType.PUSH));
        RoundPlans.pass(round, PLAYER_B);

        var laterCard = card(PLAYER_B, CardType.PUSH);

        // when / then
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.pass(round, PLAYER_A));
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.pass(round, PLAYER_B));
        assertThatExceptionOfType(RoundPlanConflictException.class)
                .isThrownBy(() -> RoundPlans.accept(round, laterCard));
    }

    @Test
    @DisplayName("pass — on a closed round — is rejected as round closed")
    void passRejectsClosedRound() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        round.close("TIMER_EXPIRED");

        // when / then
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.pass(round, PLAYER_A));
    }

    @Test
    @DisplayName("close — a passer is skipped exactly like a timed-out player, and neither counts as an action")
    void closeSkipsPassersExactlyLikeTimedOutPlayers() {
        // given
        var passer = new UUID(0, 2);
        var timedOut = new UUID(0, 1);
        var submitter = new UUID(0, 3);
        var round = openRound(List.of(passer, timedOut, submitter));
        RoundPlans.pass(round, passer);
        RoundPlans.accept(round, card(submitter, CardType.PUSH));
        round.pullEvents();

        // when
        var outcome = round.close("TIMER_EXPIRED");

        // then — one id-ordered skip list, so the order cannot tell a pass from a timeout
        assertThat(((CloseOutcome.Closed) outcome).skippedPlayerIds()).containsExactly(timedOut, passer);
        var events = round.pullEvents();
        assertThat(events)
                .filteredOn(PlayerSkipped.class::isInstance)
                .containsExactly(
                        new PlayerSkipped(GAME_ID, ERA, ROUND, timedOut, "TIMER_EXPIRED"),
                        new PlayerSkipped(GAME_ID, ERA, ROUND, passer, "TIMER_EXPIRED"));
        assertThat(events)
                .filteredOn(ActionRoundClosed.class::isInstance)
                .singleElement(type(ActionRoundClosed.class))
                .returns(1, ActionRoundClosed::totalActions);
        assertThat(round.passedPlayerIds()).containsExactly(passer);
    }

    @Test
    @DisplayName("close — every player passed — skips all of them")
    void closeAfterEveryPlayerPassedSkipsAll() {
        // given
        var round = openRound(List.of(PLAYER_A, PLAYER_B));
        RoundPlans.pass(round, PLAYER_A);
        RoundPlans.pass(round, PLAYER_B);
        round.pullEvents();

        // when
        var outcome = round.close("ALL_SUBMITTED");

        // then
        assertThat(((CloseOutcome.Closed) outcome).skippedPlayerIds()).containsExactlyInAnyOrder(PLAYER_A, PLAYER_B);
        assertThat(round.pullEvents())
                .filteredOn(ActionRoundClosed.class::isInstance)
                .singleElement(type(ActionRoundClosed.class))
                .returns(0, ActionRoundClosed::totalActions);
    }

    @Test
    @DisplayName("reconstitute — restores passed players so a pass survives a reload")
    void reconstituteRestoresPassedPlayers() {
        // given
        var pass = new RoundPlan(UUID.randomUUID(), PLAYER_A, null, null);
        var state = new ActionRound.PersistedState(
                RoundStatus.OPEN, null, List.of(PLAYER_B), List.of(), List.of(PLAYER_A), List.of(pass));

        // when
        var round = ActionRound.reconstitute(
                UUID.randomUUID(),
                new ActionRoundConfig(GAME_ID, ERA, ROUND, TIMER_SECONDS, RoundPlans.DEADLINE),
                state);

        // then
        assertThat(round.passedPlayerIds()).containsExactly(PLAYER_A);
        assertThat(round.isAcceptedReplay(pass, RoundPlans.DEADLINE)).isTrue();
        assertThatExceptionOfType(RoundPlanConflictException.class).isThrownBy(() -> RoundPlans.pass(round, PLAYER_A));
    }
}
