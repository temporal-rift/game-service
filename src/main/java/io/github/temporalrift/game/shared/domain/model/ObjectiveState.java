package io.github.temporalrift.game.shared.domain.model;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import io.github.temporalrift.game.shared.domain.event.EventsDrawn;

/** Decision facts for the current era. Persisted under the edition lock, never sent to players. */
public record ObjectiveState(
        int era,
        List<Draw> draw,
        List<Opening> opening,
        Map<UUID, Actor> actors,
        Set<UUID> momentum,
        List<Opening> pending) {
    public ObjectiveState(
            int era, List<Draw> draw, List<Opening> opening, Map<UUID, Actor> actors, Set<UUID> momentum) {
        this(era, draw, opening, actors, momentum, new ArrayList<>());
    }

    public ObjectiveState() {
        this(0, List.of(), new ArrayList<>(), new HashMap<>(), Set.of());
    }

    public record Draw(UUID eventId, UUID catalogId, boolean fresh, List<UUID> outcomes) {}

    public record Opening(UUID eventId, List<Branch> outcomes) {}

    public record Branch(UUID outcomeId, int weight, boolean eligible) {}

    public record Target(UUID eventId, UUID outcomeId) {}

    public record Reservation(UUID catalogEventId, int outcomeIndex) {}

    public record Links(Instant observed, int active, Set<UUID> confirmed, Target pending, Long revision) {
        public Links {
            if (revision != null && revision < 1) {
                throw new IllegalArgumentException("Connection revision must be positive");
            }
        }

        public Links(Instant observed, int active, Set<UUID> confirmed, Target pending) {
            this(observed, active, confirmed, pending, null);
        }

        boolean supersedes(Links previous) {
            if (previous.revision == null) {
                return revision != null || !observed.isBefore(previous.observed);
            }
            if (previous.revision.equals(revision)
                    && (active != previous.active
                            || !confirmed.equals(previous.confirmed)
                            || !Objects.equals(pending, previous.pending))) {
                throw new IllegalArgumentException("Conflicting connection revision");
            }
            return revision != null && revision > previous.revision;
        }
    }

    public record PendingWriting(Target target, boolean voided) {}

    public record Actor(
            Set<UUID> preview,
            Set<Target> commitments,
            Set<Target> active,
            Set<Target> voided,
            List<Reservation> reserved,
            List<Reservation> awaiting,
            List<Links> links,
            Set<Integer> marks,
            List<PendingWriting> pendingWritings) {
        public Actor {
            pendingWritings = pendingWritings == null ? new ArrayList<>() : new ArrayList<>(pendingWritings);
        }

        public Actor() {
            this(
                    new HashSet<>(),
                    new HashSet<>(),
                    new HashSet<>(),
                    new HashSet<>(),
                    new ArrayList<>(),
                    new ArrayList<>(),
                    new ArrayList<>(),
                    new HashSet<>(),
                    List.of());
        }

        public boolean written() {
            return !commitments.isEmpty();
        }

        private boolean awaitingEvidence() {
            return !awaiting.isEmpty()
                    || commitments.stream().anyMatch(t -> !active.contains(t) && !voided.contains(t));
        }

        public boolean live(UUID event) {
            return active.stream().anyMatch(t -> t.eventId().equals(event));
        }

        public void writing(Target target, boolean voidWriting) {
            if (!commitments.contains(target)) {
                return;
            }
            if (voidWriting) {
                voided.add(target);
                active.remove(target);
            } else if (!voided.contains(target)) {
                active.add(target);
            }
        }

        public void connection(Links value) {
            if (links.isEmpty() || value.supersedes(links.getFirst())) {
                links.clear();
                links.add(value);
            }
        }
    }

    public Actor actor(UUID id) {
        return actors.computeIfAbsent(id, ignored -> new Actor());
    }

    public ObjectiveState next(EventsDrawn events) {
        if (events.eraNumber() <= era) {
            return this;
        }
        var expected = events.events().stream()
                .map(e -> new Draw(
                        e.eventId(),
                        e.catalogEventId(),
                        e.carryOverState() == CarryOverState.FRESH,
                        e.outcomes().stream()
                                .map(EventsDrawn.Outcome::outcomeId)
                                .toList()))
                .toList();
        var next =
                new ObjectiveState(events.eraNumber(), expected, new ArrayList<>(), new HashMap<>(), new HashSet<>());
        if (era + 1 == next.era()) {
            actors.forEach((id, old) -> {
                next.actor(id).awaiting().addAll(old.reserved());
                if (old.marks().contains(era)) {
                    next.momentum().add(id);
                }
            });
        }
        return next;
    }

    public boolean ready() {
        return !opening.isEmpty();
    }

    public boolean accept(List<Opening> snapshot, int ceiling) {
        if (ready() || !pending.isEmpty() || snapshot.isEmpty() || snapshot.size() != draw.size()) {
            return releasePending();
        }
        for (int i = 0; i < snapshot.size(); i++) {
            var entry = snapshot.get(i);
            var expected = draw.get(i);
            if (!expected.eventId().equals(entry.eventId())
                    || !expected.outcomes()
                            .equals(entry.outcomes().stream()
                                    .map(Branch::outcomeId)
                                    .toList())
                    || entry.outcomes().stream().mapToInt(Branch::weight).sum() != 100
                    || entry.outcomes().stream().noneMatch(Branch::eligible)
                    || entry.outcomes().stream()
                            .anyMatch(branch -> branch.weight() < 0
                                    || branch.weight() > ceiling
                                    || (!branch.eligible() && branch.weight() != 0))) {
                return false;
            }
        }
        pending.addAll(snapshot);
        return releasePending();
    }

    /** Keep a verified opening durable while private activation facts catch up. */
    public boolean releasePending() {
        if (pending.isEmpty() || actors.values().stream().anyMatch(Actor::awaitingEvidence)) {
            return false;
        }
        opening.addAll(pending);
        pending.clear();
        return true;
    }

    /** Evidence can precede activation. Only a fresh draw matching an awaiting coordinate may retain it. */
    public void writing(UUID player, Target target, boolean voided) {
        var actor = actors.get(player);
        if (actor == null) {
            return;
        }
        if (actor.commitments().contains(target)) {
            actor.writing(target, voided);
        } else if (!ready() && actor.awaiting().stream().map(this::drawnTarget).anyMatch(target::equals)) {
            var pending = actor.pendingWritings();
            if (voided) {
                pending.removeIf(w -> w.target().equals(target));
            }
            if (pending.stream().noneMatch(w -> w.target().equals(target))) {
                pending.add(new PendingWriting(target, voided));
            }
        }
    }

    public void resolve(UUID player, Reservation reservation, Target bound) {
        var actor = actor(player);
        if (ready() || !actor.awaiting().contains(reservation)) {
            return;
        }
        if (!Objects.equals(bound, drawnTarget(reservation))) {
            return;
        }
        actor.awaiting().clear();
        if (bound != null) {
            actor.commitments().add(bound);
            actor.pendingWritings().stream()
                    .filter(w -> w.target().equals(bound))
                    .forEach(w -> actor.writing(bound, w.voided()));
        }
        actor.pendingWritings().clear();
    }

    private Target drawnTarget(Reservation reservation) {
        return draw.stream()
                .filter(d -> d.fresh()
                        && reservation.catalogEventId().equals(d.catalogId())
                        && reservation.outcomeIndex() >= 0
                        && reservation.outcomeIndex() < d.outcomes().size())
                .map(d -> new Target(d.eventId(), d.outcomes().get(reservation.outcomeIndex())))
                .findFirst()
                .orElse(null);
    }

    public int weight(UUID event, UUID outcome) {
        return opening.stream()
                .filter(e -> e.eventId().equals(event))
                .flatMap(e -> e.outcomes().stream())
                .filter(b -> b.eligible() && b.outcomeId().equals(outcome))
                .mapToInt(Branch::weight)
                .findFirst()
                .orElse(-1);
    }

    public boolean trailing(UUID event, UUID outcome) {
        int value = weight(event, outcome);
        return value >= 0
                && opening.stream()
                        .filter(e -> e.eventId().equals(event))
                        .flatMap(e -> e.outcomes().stream())
                        .anyMatch(b -> b.eligible() && b.weight() > value);
    }
}
