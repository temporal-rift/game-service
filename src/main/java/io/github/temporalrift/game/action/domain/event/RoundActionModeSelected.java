package io.github.temporalrift.game.action.domain.event;

import java.util.UUID;

import io.github.temporalrift.game.shared.domain.model.ActionMode;

public record RoundActionModeSelected(UUID gameId, ActionMode actionMode) implements ActionEventPayload {}
