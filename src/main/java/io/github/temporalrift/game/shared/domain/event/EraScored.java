package io.github.temporalrift.game.shared.domain.event;

/** Internal scoring handoff. The public marks snapshot carries no resolution metadata. */
public record EraScored(ObjectiveMarksBanked snapshot, int cascadeCount) {}
