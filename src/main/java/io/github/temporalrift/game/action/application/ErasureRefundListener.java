package io.github.temporalrift.game.action.application;

import java.util.Objects;

import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.action.domain.port.out.ActionRoundRepository;
import io.github.temporalrift.game.action.domain.port.out.SpecialActionEraUsageRepository;
import io.github.temporalrift.game.shared.domain.event.ErasureRefund;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

@Component
class ErasureRefundListener {
    private final ActionRoundRepository rounds;
    private final SpecialActionEraUsageRepository usage;

    ErasureRefundListener(ActionRoundRepository rounds, SpecialActionEraUsageRepository usage) {
        this.rounds = rounds;
        this.usage = usage;
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void refund(ErasureRefund fact) {
        var round = rounds.findByGameIdAndEraNumberAndRoundNumber(fact.gameId(), fact.eraNumber(), 2);
        if (round.isEmpty()
                || round.get().closedReason() == null
                || round.get().liveActions().stream().noneMatch(action -> matches(action, fact))) {
            return;
        }
        usage.findByGameIdAndEraNumberAndPlayerId(fact.gameId(), fact.eraNumber(), fact.playerId())
                .filter(value -> value.refundAnnihilate())
                .ifPresent(usage::save);
    }

    private static boolean matches(SubmittedAction action, ErasureRefund fact) {
        return action instanceof SubmittedAction.SpecialActionSubmission special
                && special.specialAction() == SpecialAction.ANNIHILATE
                && special.playerId().equals(fact.playerId())
                && Objects.equals(special.targetEventId(), fact.eventId())
                && Objects.equals(special.targetOutcomeId(), fact.outcomeId());
    }
}
