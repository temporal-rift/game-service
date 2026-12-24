package io.github.temporalrift.game.scoring.infrastructure.adapter.in.kafka;

import java.util.List;

import org.mapstruct.Mapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.AnnihilationResolvedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainBrokenPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainLinkAddedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainLinkInvalidatedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.CorruptInversionConfirmedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.MimicCopyResolvedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.OutcomeAppliedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ParadoxCascadedPayload;
import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainBroken;
import io.github.temporalrift.game.scoring.domain.event.ChainCompleted;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkAdded;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.CorruptInversionConfirmed;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.event.OutcomeApplied;
import io.github.temporalrift.game.scoring.domain.event.ParadoxCascaded;

/** Maps the published {@code timeline.events} payloads onto the scoring module's own event records. */
@Mapper(componentModel = "spring")
interface TimelineScoringWireMapper {

    OutcomeApplied fromWire(OutcomeAppliedPayload payload);

    ChainCompleted fromWire(ChainCompletedPayload payload);

    ChainLinkAdded fromWire(ChainLinkAddedPayload payload);

    ChainBroken fromWire(ChainBrokenPayload payload);

    ChainLinkInvalidated fromWire(ChainLinkInvalidatedPayload payload);

    EraResolutionCompleted fromWire(EraResolutionCompletedPayload payload);

    CorruptInversionConfirmed fromWire(CorruptInversionConfirmedPayload payload);

    MimicCopyResolved fromWire(MimicCopyResolvedPayload payload);

    /** An absent {@code blockedByChainProtection} means the Annihilate was not blocked. */
    default AnnihilationResolved fromWire(AnnihilationResolvedPayload payload) {
        return new AnnihilationResolved(
                payload.gameId(),
                payload.eraNumber(),
                payload.roundNumber(),
                payload.annihilatingPlayerId(),
                payload.targetEventId(),
                payload.targetOutcomeId(),
                payload.erased(),
                payload.wasLeading(),
                Boolean.TRUE.equals(payload.blockedByChainProtection()));
    }

    /**
     * {@code detonatedByPlayerIds} is optional in the contract, defaulting to an empty list. Normalizing it here
     * keeps the null off the non-null cascade-fact column and out of the era score evaluator, which reads the list
     * to decide the penalty multiplier.
     */
    default ParadoxCascaded fromWire(ParadoxCascadedPayload payload) {
        // One fact per affected event. The first finding in deterministic order identifies the cascade.
        var findings = payload.paradoxIds();
        if (findings == null || findings.isEmpty()) {
            throw new IllegalArgumentException("A cascade requires paradoxIds");
        }
        return new ParadoxCascaded(
                payload.gameId(),
                payload.eraNumber(),
                findings.getFirst(),
                payload.affectedEventId(),
                payload.detonatedByPlayerIds() == null ? List.of() : List.copyOf(payload.detonatedByPlayerIds()));
    }
}
