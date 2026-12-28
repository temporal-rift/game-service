package io.github.temporalrift.game.scoring.application.listener;

import java.time.Clock;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.events.ApplicationModuleListener;
import org.springframework.stereotype.Component;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringEventPublisher;
import io.github.temporalrift.game.shared.application.SagaHandoffPublisher;
import io.github.temporalrift.game.shared.domain.event.EraScored;
import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.messaging.DomainEventEnvelope;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@Component
class ObjectiveSettlementListener {
    private final ObjectiveLedgerRepository ledgers;
    private final ScoringEventPublisher events;
    private final SagaHandoffPublisher handoff;
    private final Clock clock;

    ObjectiveSettlementListener(
            ObjectiveLedgerRepository ledgers,
            ScoringEventPublisher events,
            ApplicationEventPublisher publisher,
            Clock clock) {
        this.ledgers = ledgers;
        this.events = events;
        this.handoff = new SagaHandoffPublisher(publisher);
        this.clock = clock;
    }

    @ApplicationModuleListener
    void bank(ObjectiveEraSettled era) {
        ledgers.append(era)
                .ifPresent(snapshot -> handoff.publish(
                        events::publish,
                        DomainEventEnvelope.create(
                                era.gameId(),
                                "PlayerScore",
                                era.gameId(),
                                DomainEventEnvelope.SCHEMA_VERSION_V1,
                                snapshot,
                                clock),
                        new EraScored(snapshot, era.cascadeCount())));
    }
}
