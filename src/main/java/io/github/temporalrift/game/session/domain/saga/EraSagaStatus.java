package io.github.temporalrift.game.session.domain.saga;

public enum EraSagaStatus {
    RUNNING,
    WAITING_HAND_SELECTION,
    WAITING_DECLARATION,
    WAITING_ROUND_1,
    WAITING_ROUND_2,
    WAITING_BANDS,
    WAITING_ROUND_3,
    WAITING_SCORES,
    /** The era's scores are in and its placement was requested; the ending waits for the standings. */
    WAITING_STANDINGS,
    COMPLETED,
    FAILED;

    /** Whether the era-end decision is still to be taken, so any other ending must defer to it. */
    public boolean awaitsEraEndDecision() {
        return this == WAITING_SCORES || this == WAITING_STANDINGS;
    }
}
