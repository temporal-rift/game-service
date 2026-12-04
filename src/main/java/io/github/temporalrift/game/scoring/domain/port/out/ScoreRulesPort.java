package io.github.temporalrift.game.scoring.domain.port.out;

import java.util.List;

import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;

public interface ScoreRulesPort {

    int pointsDelta(ScoreReason reason);

    /**
     * Whether erasing an event's written outcome at or after its writing scores nothing: no Eraser credit, and the
     * Prophet's writing and Fulfillment on that event expire.
     */
    boolean writtenOutcomeShieldsAnnihilation();

    /**
     * Whether an Expose scores only when its revealed signature's event is the event named by the Activist's own
     * recorded declaration of the era.
     */
    boolean exposeRequiresDeclaredEvent();

    /**
     * Whether an Annihilate earns {@code ANNIHILATED_OUTCOME}, and its objective step, only when its event's outcome
     * reports that the erasure changed the winner.
     */
    boolean annihilationRequiresConsequence();

    /**
     * Whether an Activist declaration or a Revisionist Rewrite whose named outcome was annihilated in the era resolves
     * void: no win and no miss, as a stalled bet.
     */
    boolean erasedOutcomeVoidsBets();

    /**
     * Groups of reasons of which a seat is credited only one per era, each in priority order: the first listed reason
     * that occurs is credited, every other occurrence is suppressed. Empty when no group is configured.
     */
    List<List<ScoreReason>> creditGroups();

    /**
     * Whether {@code MIMIC_CONTRIBUTED_TO_WIN} needs the Mimic to have copied another player's transfer to its
     * outcome, with the copy taking effect.
     */
    boolean mimicRequiresCopiedTransfer();
}
