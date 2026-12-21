package io.github.temporalrift.game.shared.domain.model;

/** Immutable contract editions. Persist the edition so that a later rollout cannot change a running game. */
public enum ObjectiveMarkRules {
    FIVE_ERAS(5, 1);

    private final int maxEras;
    private final int maxMarksPerEra;

    ObjectiveMarkRules(int maxEras, int maxMarksPerEra) {
        this.maxEras = maxEras;
        this.maxMarksPerEra = maxMarksPerEra;
    }

    public int maxEras() {
        return maxEras;
    }

    public int maxMarksPerEra() {
        return maxMarksPerEra;
    }
}
