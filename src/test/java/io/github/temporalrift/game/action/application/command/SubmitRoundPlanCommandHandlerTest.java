package io.github.temporalrift.game.action.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.ActivistMomentumEligibility;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanValidationException;
import io.github.temporalrift.game.action.domain.event.ActorRoundPlanLocked;
import io.github.temporalrift.game.action.domain.playerstate.PlayerState;
import io.github.temporalrift.game.action.domain.port.out.ActionEventPublisher;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.PlayerStateRepository;
import io.github.temporalrift.game.action.domain.port.out.SealGameUsageRepository;
import io.github.temporalrift.game.action.domain.port.out.SpecialActionEraUsageRepository;
import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

class SubmitRoundPlanCommandHandlerTest {
    @Test
    void objectivePreviewLocksWithoutWritingAndRestoresExactReceipt() {
        var game = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
        var rounds = mock(ActionRoundRepository.class);
        var players = mock(PlayerStateRepository.class);
        var states = mock(ObjectiveStateRepository.class);
        var events = mock(ActionEventPublisher.class);
        var rules = mock(GameRulesPort.class);
        var usage = mock(SpecialActionEraUsageRepository.class);
        var limits = mock(GameEraLimits.class);
        var specials = new PlanSpecialReservation(
                rounds,
                mock(ActivistEraStateRepository.class),
                usage,
                mock(SealGameUsageRepository.class),
                mock(ActionTargetValidator.class),
                mock(ActivistMomentumEligibility.class),
                mock(GameParticipantValidator.class),
                mock(StalledEventTargetLock.class),
                rules,
                limits);
        var handler = new SubmitRoundPlanCommandHandler(
                rounds, players, mock(PlanCardValidator.class), specials, events, states, clock);
        var player = new PlayerState(UUID.randomUUID(), game, actor);
        player.assignFaction(Faction.PROPHETS);
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(
                        game, 1, 1, 60, ActionMode.TWO_SLOT, clock.instant().plusSeconds(60)),
                List.of(actor));
        when(rounds.findByGameIdAndEraNumberAndRoundNumberWithLock(game, 1, 1)).thenReturn(Optional.of(round));
        when(players.findByGameIdAndPlayerId(game, actor)).thenReturn(Optional.of(player));
        var state = new ObjectiveState(
                1,
                List.of(),
                List.of(new ObjectiveState.Opening(UUID.randomUUID(), List.of())),
                new HashMap<>(),
                Set.of());
        when(states.lockState(game)).thenReturn(Optional.of(state));
        var choice = new RoundPlan.Special(
                SpecialAction.FORESIGHT, null, null, null, RoundPlan.ForesightMode.PREVIEW_ONLY, null);
        var plan = new RoundPlan(UUID.randomUUID(), actor, null, choice);
        assertThat(handler.handle(game, 1, 1, plan)).isEqualTo(plan.planId());
        assertThat(handler.handle(game, 1, 1, plan)).isEqualTo(plan.planId());
        assertThat(state.actor(actor).written()).isFalse();
        verify(states).saveState(game, state);
        verify(usage, never()).save(any());
    }

    @Test
    void jammedThreadRejectsTheWholePairThenPushAloneLocksAndReplays() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var cardId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();
        var clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
        var rounds = mock(ActionRoundRepository.class);
        var players = mock(PlayerStateRepository.class);
        var events = mock(ActionEventPublisher.class);
        var targets = mock(ActionTargetValidator.class);
        var participants = mock(GameParticipantValidator.class);
        var stalled = mock(StalledEventTargetLock.class);
        var rules = mock(GameRulesPort.class);
        var usage = mock(SpecialActionEraUsageRepository.class);
        var eraLimits = mock(GameEraLimits.class);
        var cards = new PlanCardValidator(targets, participants, stalled, eraLimits);
        var specials = new PlanSpecialReservation(
                rounds,
                mock(ActivistEraStateRepository.class),
                usage,
                mock(SealGameUsageRepository.class),
                targets,
                mock(ActivistMomentumEligibility.class),
                participants,
                stalled,
                rules,
                eraLimits);
        var states = mock(ObjectiveStateRepository.class);
        var branch = new ObjectiveState.Branch(outcomeId, 50, true);
        var opening = new ObjectiveState.Opening(eventId, List.of(branch));
        when(states.lockState(gameId))
                .thenReturn(Optional.of(new ObjectiveState(1, List.of(), List.of(opening), new HashMap<>(), Set.of())));
        var handler = new SubmitRoundPlanCommandHandler(rounds, players, cards, specials, events, states, clock);
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(
                        gameId, 1, 2, 60, ActionMode.TWO_SLOT, clock.instant().plusSeconds(60)),
                List.of(playerId));
        var player = new PlayerState(UUID.randomUUID(), gameId, playerId);
        player.assignFaction(Faction.WEAVERS);
        player.applyJam();
        player.receiveHand(List.of(new PlayerState.CardInstance(cardId, CardType.PUSH, CardGrade.I)));
        when(rounds.findByGameIdAndEraNumberAndRoundNumberWithLock(gameId, 1, 2))
                .thenReturn(Optional.of(round));
        when(players.findByGameIdAndPlayerId(gameId, playerId)).thenReturn(Optional.of(player));
        var card = new RoundPlan.Card(cardId, eventId, null, null, outcomeId, null, null, null);
        var pair = new RoundPlan(
                UUID.randomUUID(),
                playerId,
                card,
                new RoundPlan.Special(SpecialAction.THREAD, eventId, outcomeId, null));
        assertThatThrownBy(() -> handler.handle(gameId, 1, 2, pair)).isInstanceOf(RoundPlanValidationException.class);
        assertThat(player.hand())
                .extracting(PlayerState.CardInstance::cardInstanceId)
                .containsExactly(cardId);
        assertThat(round.pendingPlayerIds()).containsExactly(playerId);
        verify(usage, never()).save(any());
        verify(rounds, never()).save(any());
        var plan = new RoundPlan(UUID.randomUUID(), playerId, card, null);
        assertThat(handler.handle(gameId, 1, 2, plan)).isEqualTo(plan.planId());
        assertThat(player.hand()).isEmpty();
        assertThat(round.pendingPlayerIds()).isEmpty();
        assertThat(handler.handle(gameId, 1, 2, plan)).isEqualTo(plan.planId());
        verify(rounds).save(round);
        verify(events)
                .publish(argThat(event -> event.payload() instanceof ActorRoundPlanLocked locked
                        && locked.plan().planId().equals(plan.planId())));
    }
}
