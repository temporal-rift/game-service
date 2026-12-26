package io.github.temporalrift.game.shared.domain.port.out;

import java.util.Map;
import java.util.Set;

import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.SpecialAction;

public interface GameRulesPort {

    int cardsPerHand();

    int actionRoundTimerSeconds(int playerCount);

    int declarationTimerSeconds(int playerCount);

    /** Faction specials limited to one accepted use per player per era. */
    Set<SpecialAction> onceEraBudgetedSpecials();

    /** Maximum accepted Seal uses per player per game. */
    int sealMaxUsesPerGame();

    /** First action round (1 to 3) of every era in which a submitted Annihilate is accepted. */
    int annihilateEarliestRound();

    /**
     * Last action round (1 to 3) of every era in which a submitted faction bet (Thread, Reweave, Rewrite, Fulfillment)
     * is accepted.
     */
    int factionBetLatestRound();

    /** Final era number; Stall promises a next era that does not exist at or beyond this era. */
    int maxEras();

    Map<CardCategory, Integer> cardCategoryWeights();

    Map<CardGrade, Integer> cardGradeWeights();
}
