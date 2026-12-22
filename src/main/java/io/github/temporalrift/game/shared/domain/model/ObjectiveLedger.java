package io.github.temporalrift.game.shared.domain.model;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;

/** Bounded by the pinned edition. Each entry is also the immutable public outbox snapshot. */
public record ObjectiveLedger(List<ObjectiveMarksBanked> history) {
    public ObjectiveLedger {
        history = List.copyOf(history);
    }

    public int total(UUID player) {
        if (history.isEmpty()) {
            return 0;
        }
        return history.getLast().marks().stream()
                .filter(mark -> mark.playerId().equals(player))
                .findFirst()
                .orElseThrow()
                .total();
    }

    public ObjectiveLedger bank(ObjectiveEraSettled era, ObjectiveMarkRules rules) {
        if (era.eraNumber() != history.size() + 1 || era.eraNumber() > rules.maxEras()) {
            throw new IllegalStateException("Nonconsecutive objective settlement");
        }
        if (!history.isEmpty()) {
            var previous = history.getLast();
            if (!previous.gameId().equals(era.gameId())
                    || !previous.marks().stream().map(Mark::playerId).toList().equals(era.seats())) {
                throw new IllegalStateException("Objective roster changed");
            }
        }
        var marks = era.seats().stream()
                .map(player -> {
                    int delta = era.recipients().contains(player) ? rules.maxMarksPerEra() : 0;
                    return new Mark(player, delta, total(player) + delta);
                })
                .toList();
        var updated = new ArrayList<>(history);
        updated.add(new ObjectiveMarksBanked(era.gameId(), era.eraNumber(), marks));
        return new ObjectiveLedger(updated);
    }
}
