package io.github.temporalrift.game.action.domain.handselection;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

import io.github.temporalrift.game.shared.domain.event.HandDealt;
import io.github.temporalrift.game.shared.domain.event.HandSelected;

public record HandSelection(
        UUID id,
        UUID gameId,
        int eraNumber,
        UUID playerId,
        HandSelectionStatus status,
        Instant selectionExpiresAt,
        int requiredSelectionCount,
        List<HandDealt.CardInstance> dealtCards,
        List<HandDealt.CardInstance> selectedCards,
        HandSelected.SelectionOrigin selectionOrigin) {

    public HandSelection {
        if (requiredSelectionCount < 4 || requiredSelectionCount > 6 || requiredSelectionCount > dealtCards.size()) {
            throw new IllegalArgumentException("Invalid hand size for the pending deal");
        }
    }

    public static HandSelection open(HandDealt event) {
        return new HandSelection(
                UUID.nameUUIDFromBytes((event.gameId() + ":" + event.eraNumber() + ":" + event.playerId())
                        .getBytes(StandardCharsets.UTF_8)),
                event.gameId(),
                event.eraNumber(),
                event.playerId(),
                HandSelectionStatus.OPEN,
                event.selectionExpiresAt(),
                event.requiredSelectionCount(),
                List.copyOf(event.cards()),
                List.of(),
                null);
    }

    public HandSelection select(Set<UUID> keptCardInstanceIds, Instant now) {
        assertOpen(now);
        if (keptCardInstanceIds.size() != requiredSelectionCount
                || !dealtCards.stream()
                        .map(HandDealt.CardInstance::cardInstanceId)
                        .collect(Collectors.toSet())
                        .containsAll(keptCardInstanceIds)) {
            throw new InvalidHandSelectionException();
        }
        return resolved(
                dealtCards.stream()
                        .filter(card -> keptCardInstanceIds.contains(card.cardInstanceId()))
                        .toList(),
                HandSelected.SelectionOrigin.PLAYER);
    }

    public HandSelection selectRandomOnExpiry(Instant now, RandomGenerator random) {
        if (status != HandSelectionStatus.OPEN || now.isBefore(selectionExpiresAt)) {
            return this;
        }
        // Uniform discards without replacement preserve the original order of the retained slots.
        var kept = new ArrayList<>(dealtCards);
        while (kept.size() > requiredSelectionCount) {
            kept.remove(random.nextInt(kept.size()));
        }
        return resolved(kept, HandSelected.SelectionOrigin.TIMEOUT_RANDOM);
    }

    public HandSelected toEvent() {
        return new HandSelected(gameId, eraNumber, playerId, selectionOrigin, selectedCards);
    }

    private void assertOpen(Instant now) {
        if (status == HandSelectionStatus.SELECTED) {
            throw new HandSelectionAlreadyResolvedException(gameId, eraNumber, playerId);
        }
        if (!now.isBefore(selectionExpiresAt)) {
            throw new HandSelectionNotOpenException(gameId, eraNumber, playerId);
        }
    }

    private HandSelection resolved(List<HandDealt.CardInstance> cards, HandSelected.SelectionOrigin origin) {
        return new HandSelection(
                id,
                gameId,
                eraNumber,
                playerId,
                HandSelectionStatus.SELECTED,
                selectionExpiresAt,
                requiredSelectionCount,
                dealtCards,
                List.copyOf(cards),
                origin);
    }
}
