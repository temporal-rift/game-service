package io.github.temporalrift.game.action.application.command;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.action.application.ActionTargetValidator;
import io.github.temporalrift.game.action.application.ActivistMomentumEligibility;
import io.github.temporalrift.game.action.application.GameParticipantValidator;
import io.github.temporalrift.game.action.application.StalledEventTargetLock;
import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlanConflictException;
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
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.GameRulesPort;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@PersistenceIntegrationTest
class RoundPlanPersistenceIT {
    @Autowired
    ActionRoundRepository rounds;

    @Autowired
    PlayerStateRepository players;

    @Autowired
    EntityManager entityManager;

    @Autowired
    GameEditionRepository editions;

    @Autowired
    ObjectiveStateRepository states;

    @ParameterizedTest
    @CsvSource({"false,false", "true,false", "false,true", "true,true"})
    void reloadsReceiptWithoutDoubleSpending(boolean withCard, boolean withSpecial) {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        var cardId = UUID.randomUUID();
        var eventId = UUID.randomUUID();
        var outcomeId = UUID.randomUUID();
        var clock = Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC);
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
        var branch = new ObjectiveState.Branch(outcomeId, 50, true);
        var opening = new ObjectiveState.Opening(eventId, List.of(branch));
        var handler = new SubmitRoundPlanCommandHandler(rounds, players, cards, specials, events, states, clock);
        var roundId = UUID.randomUUID();
        rounds.save(new ActionRound(
                roundId,
                new ActionRoundConfig(
                        gameId, 1, 1, 60, ActionMode.TWO_SLOT, clock.instant().plusSeconds(60)),
                List.of(playerId)));
        var player = new PlayerState(UUID.randomUUID(), gameId, playerId);
        player.assignFaction(Faction.PROPHETS);
        player.receiveHand(List.of(new PlayerState.CardInstance(cardId, CardType.PUSH, CardGrade.I)));
        players.save(player);
        reload();

        var pass = new RoundPlan(UUID.randomUUID(), playerId, null, null);
        assertThatThrownBy(() -> handler.handle(gameId, 1, 1, pass)).isInstanceOf(RoundPlanConflictException.class);
        editions.recordIfAbsent(gameId, ObjectiveMarkRules.FIVE_ERAS);
        assertThatThrownBy(() -> handler.handle(gameId, 1, 1, pass)).isInstanceOf(RoundPlanConflictException.class);
        states.saveState(gameId, new ObjectiveState(1, List.of(), List.of(opening), new HashMap<>(), Set.of()));
        reload();

        var card = new RoundPlan.Card(cardId, eventId, null, null, outcomeId, null, null, null);
        var preview = new RoundPlan.Special(
                SpecialAction.FORESIGHT, null, null, null, RoundPlan.ForesightMode.PREVIEW_ONLY, null);
        var invalid = new RoundPlan(
                UUID.randomUUID(),
                playerId,
                card,
                new RoundPlan.Special(SpecialAction.REWEAVE, eventId, outcomeId, null));
        assertThatThrownBy(() -> handler.handle(gameId, 1, 1, invalid))
                .isInstanceOf(RoundPlanValidationException.class);
        reload();
        assertThat(rounds.findById(roundId).orElseThrow().acceptedPlans()).isEmpty();
        assertThat(players.findByGameIdAndPlayerId(gameId, playerId)
                        .orElseThrow()
                        .hand())
                .hasSize(1);

        var plan = new RoundPlan(UUID.randomUUID(), playerId, withCard ? card : null, withSpecial ? preview : null);
        assertThat(handler.handle(gameId, 1, 1, plan)).isEqualTo(plan.planId());
        reload();
        states.saveState(gameId, new ObjectiveState());
        reload();
        assertThat(handler.handle(gameId, 1, 1, plan)).isEqualTo(plan.planId());
        var changed = new RoundPlan(plan.planId(), playerId, withCard ? null : card, plan.special());
        assertThatThrownBy(() -> handler.handle(gameId, 1, 1, changed)).isInstanceOf(RoundPlanConflictException.class);
        reload();
        assertThat(rounds.findById(roundId).orElseThrow().acceptedPlans()).containsExactly(plan);
        assertThat(players.findByGameIdAndPlayerId(gameId, playerId)
                        .orElseThrow()
                        .hand())
                .hasSize(withCard ? 0 : 1);
        verify(events)
                .publish(argThat(event -> event.payload() instanceof ActorRoundPlanLocked locked
                        && locked.plan().planId().equals(plan.planId())));
    }

    private void reload() {
        entityManager.flush();
        entityManager.clear();
    }
}
