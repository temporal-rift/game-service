package io.github.temporalrift.game.action.domain.event;

import java.util.UUID;

public record RoundActionModeSelected(UUID gameId) implements ActionEventPayload {}
