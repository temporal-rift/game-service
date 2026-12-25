package io.github.temporalrift.game.action.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.ActionRoundConfig;
import io.github.temporalrift.game.action.domain.actionround.RoundPlan;
import io.github.temporalrift.game.action.domain.actionround.RoundPlans;
import io.github.temporalrift.game.action.domain.actionround.RoundStatus;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

@ExtendWith(MockitoExtension.class)
class ActionRoundRepositoryAdapterTest {

    @Mock
    ActionRoundJpaRepository jpaRepository;

    @InjectMocks
    ActionRoundRepositoryAdapter adapter;

    @Test
    void restoresAcceptedReceiptAndDeadlineAfterRoundClosure() {
        var player = UUID.randomUUID();
        var gameId = UUID.randomUUID();
        var deadline = Instant.parse("2026-01-01T00:01:00Z");
        var round =
                new ActionRound(UUID.randomUUID(), new ActionRoundConfig(gameId, 1, 1, 60, deadline), List.of(player));
        var plan = new RoundPlan(UUID.randomUUID(), player, null, null);
        round.acceptPlan(plan, null, null, deadline.minusSeconds(1));
        round.close("ALL_SUBMITTED");
        adapter.save(round);
        var captor = ArgumentCaptor.forClass(ActionRoundJpaEntity.class);
        then(jpaRepository).should().save(captor.capture());
        given(jpaRepository.findById(round.id())).willReturn(Optional.of(captor.getValue()));
        var loaded = adapter.findById(round.id()).orElseThrow();
        assertThat(loaded.deadline()).isEqualTo(deadline);
        assertThat(loaded.isAcceptedReplay(plan, deadline.plusSeconds(5))).isTrue();
    }

    @Test
    void save_mapsDomainToEntity() {
        var playerId = UUID.randomUUID();
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(UUID.randomUUID(), 1, 2, 45, RoundPlans.DEADLINE),
                List.of(playerId));
        round.pullEvents();
        var cardId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var sourceOutcomeId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        RoundPlans.accept(
                round,
                new SubmittedAction.CardAction(
                        playerId,
                        cardId,
                        CardType.SWING,
                        CardGrade.II,
                        targetEventId,
                        sourceOutcomeId,
                        targetOutcomeId,
                        null));
        round.close("TIMER_EXPIRED");

        adapter.save(round);

        var captor = ArgumentCaptor.forClass(ActionRoundJpaEntity.class);
        then(jpaRepository).should().save(captor.capture());
        var entity = captor.getValue();
        assertThat(entity.getId()).isEqualTo(round.id());
        assertThat(entity.getGameId()).isEqualTo(round.gameId());
        assertThat(entity.getStatus()).isEqualTo(RoundStatus.CLOSED.name());
        assertThat(entity.getTimerSeconds()).isEqualTo(45);
        assertThat(entity.getClosedReason()).isEqualTo("TIMER_EXPIRED");
        assertThat(entity.getPendingPlayerIds()).isEmpty();
        assertThat(entity.getSubmittedActions())
                .containsExactly(new StoredSubmittedAction(
                        "CARD",
                        playerId,
                        cardId,
                        CardType.SWING.name(),
                        CardGrade.II.name(),
                        null,
                        null,
                        targetEventId,
                        sourceOutcomeId,
                        targetOutcomeId,
                        null));
    }

    @Test
    void findById_mapsEntityToDomain() {
        var entity = new ActionRoundJpaEntity();
        entity.setId(UUID.randomUUID());
        entity.setGameId(UUID.randomUUID());
        entity.setEraNumber(1);
        entity.setRoundNumber(3);
        entity.setStatus(RoundStatus.CLOSED.name());
        entity.setTimerSeconds(30);
        entity.setDeadline(RoundPlans.DEADLINE);
        entity.setClosedReason("ALL_SUBMITTED");
        entity.setPendingPlayerIds(new UUID[0]);
        entity.setPassedPlayerIds(new UUID[0]);
        entity.setSubmittedActions(List.of(new StoredSubmittedAction(
                "SPECIAL",
                UUID.randomUUID(),
                null,
                null,
                Faction.PROPHETS.name(),
                SpecialAction.SEAL.name(),
                UUID.randomUUID(),
                null,
                UUID.randomUUID(),
                UUID.randomUUID())));
        given(jpaRepository.findById(entity.getId())).willReturn(Optional.of(entity));

        var loaded = adapter.findById(entity.getId());

        assertThat(loaded).isPresent();
        assertThat(loaded.get().status()).isEqualTo(RoundStatus.CLOSED);
        assertThat(loaded.get().timerSeconds()).isEqualTo(30);
        assertThat(loaded.get().closedReason()).isEqualTo("ALL_SUBMITTED");
        assertThat(loaded.get().submittedActions())
                .singleElement()
                .isInstanceOf(SubmittedAction.SpecialActionSubmission.class);
    }

    @Test
    void findById_mapsCardSourceOutcomeToDomain() {
        var entity = new ActionRoundJpaEntity();
        var sourceOutcomeId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        entity.setId(UUID.randomUUID());
        entity.setGameId(UUID.randomUUID());
        entity.setEraNumber(1);
        entity.setRoundNumber(3);
        entity.setStatus(RoundStatus.CLOSED.name());
        entity.setTimerSeconds(30);
        entity.setDeadline(RoundPlans.DEADLINE);
        entity.setClosedReason("ALL_SUBMITTED");
        entity.setPendingPlayerIds(new UUID[0]);
        entity.setPassedPlayerIds(new UUID[0]);
        entity.setSubmittedActions(List.of(new StoredSubmittedAction(
                "CARD",
                UUID.randomUUID(),
                UUID.randomUUID(),
                CardType.SWING.name(),
                CardGrade.III.name(),
                null,
                null,
                UUID.randomUUID(),
                sourceOutcomeId,
                targetOutcomeId,
                null)));
        given(jpaRepository.findById(entity.getId())).willReturn(Optional.of(entity));

        var loaded = adapter.findById(entity.getId());

        assertThat(loaded)
                .get()
                .satisfies(round -> assertThat(round.submittedActions())
                        .singleElement()
                        .isInstanceOfSatisfying(SubmittedAction.CardAction.class, card -> {
                            assertThat(card.grade()).isEqualTo(CardGrade.III);
                            assertThat(card.sourceOutcomeId()).isEqualTo(sourceOutcomeId);
                            assertThat(card.targetOutcomeId()).isEqualTo(targetOutcomeId);
                        }));
    }

    @Test
    void save_mapsPassedPlayersSeparatelyFromSubmittedActions() {
        var passerId = UUID.randomUUID();
        var pendingId = UUID.randomUUID();
        var round = new ActionRound(
                UUID.randomUUID(),
                new ActionRoundConfig(UUID.randomUUID(), 1, 2, 45, RoundPlans.DEADLINE),
                List.of(passerId, pendingId));
        RoundPlans.pass(round, passerId);

        adapter.save(round);

        var captor = ArgumentCaptor.forClass(ActionRoundJpaEntity.class);
        then(jpaRepository).should().save(captor.capture());
        assertThat(captor.getValue().getPassedPlayerIds()).containsExactly(passerId);
        assertThat(captor.getValue().getPendingPlayerIds()).containsExactly(pendingId);
        assertThat(captor.getValue().getSubmittedActions()).isEmpty();
    }

    @Test
    void findById_restoresPassedPlayers() {
        var passerId = UUID.randomUUID();
        var entity = new ActionRoundJpaEntity();
        entity.setId(UUID.randomUUID());
        entity.setGameId(UUID.randomUUID());
        entity.setEraNumber(1);
        entity.setRoundNumber(2);
        entity.setStatus(RoundStatus.OPEN.name());
        entity.setTimerSeconds(30);
        entity.setDeadline(RoundPlans.DEADLINE);
        entity.setPendingPlayerIds(new UUID[0]);
        entity.setPassedPlayerIds(new UUID[] {passerId});
        entity.setSubmittedActions(List.of());
        given(jpaRepository.findById(entity.getId())).willReturn(Optional.of(entity));

        var loaded = adapter.findById(entity.getId());

        assertThat(loaded).get().satisfies(round -> {
            assertThat(round.passedPlayerIds()).containsExactly(passerId);
            assertThat(round.submittedActions()).isEmpty();
        });
    }
}
