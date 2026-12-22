package io.github.temporalrift.game.action.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.action.domain.actionround.ActionRound;
import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.SpecialActionEraUsageRepository;
import io.github.temporalrift.game.action.domain.specialactionerausage.SpecialActionEraUsage;
import io.github.temporalrift.game.shared.domain.event.ErasureRefund;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

class ErasureRefundListenerTest {
    @Test
    void onlyMatchingLiveAttemptCanBeRefundedOnceWithoutChangingPlan() {
        var rounds = mock(ActionRoundRepository.class);
        var usage = mock(SpecialActionEraUsageRepository.class);
        var listener = new ErasureRefundListener(rounds, usage);
        var fact = new ErasureRefund(UUID.randomUUID(), 2, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var claimed = new SpecialActionEraUsage(UUID.randomUUID(), fact.gameId(), 2, fact.playerId());
        claimed.claim(SpecialAction.ANNIHILATE);
        claimed.claim(SpecialAction.CORRUPT);
        var round = mock(ActionRound.class);
        when(rounds.findByGameIdAndEraNumberAndRoundNumber(fact.gameId(), 2, 2)).thenReturn(Optional.of(round));
        when(round.closedReason()).thenReturn("ALL_SUBMITTED");
        when(usage.findByGameIdAndEraNumberAndPlayerId(fact.gameId(), 2, fact.playerId()))
                .thenReturn(Optional.of(claimed));
        listener.refund(fact);
        assertThat(claimed.claimedSpecials()).contains(SpecialAction.ANNIHILATE);
        when(round.liveActions())
                .thenReturn(List.of(new SubmittedAction.SpecialActionSubmission(
                        fact.playerId(),
                        Faction.ERASERS,
                        SpecialAction.ANNIHILATE,
                        null,
                        null,
                        fact.eventId(),
                        fact.outcomeId(),
                        null)));
        listener.refund(fact);
        listener.refund(fact);
        assertThat(claimed.claimedSpecials()).containsExactly(SpecialAction.CORRUPT);
        verify(usage).save(claimed);
        verify(rounds, never()).save(round);
    }
}
