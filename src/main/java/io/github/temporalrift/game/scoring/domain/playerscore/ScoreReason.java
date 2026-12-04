package io.github.temporalrift.game.scoring.domain.playerscore;

import io.github.temporalrift.game.shared.domain.model.Faction;

public enum ScoreReason {
    ANNIHILATED_OUTCOME(Faction.ERASERS),
    /**
     * A creditable, unshielded Annihilate that did not change its event's winner; recorded only while erasures need
     * a consequence, and never a step toward the Eraser objective.
     */
    ANNIHILATION_WASTED(Faction.ERASERS),
    CORRUPTED_OPPONENT_CARD(Faction.ERASERS),
    EVENT_RESOLVED_AS_WRITTEN(Faction.PROPHETS),
    FULFILLMENT_SUCCEEDED(Faction.PROPHETS),
    EVENT_RESOLVED_DIFFERENTLY_THAN_WRITTEN(Faction.PROPHETS),
    SECRET_OUTCOME_WON(Faction.REVISIONISTS),
    SECRET_OUTCOME_MISSED(Faction.REVISIONISTS),
    MIMIC_NEVER_TRACED(Faction.REVISIONISTS),
    MIMIC_CONTRIBUTED_TO_WIN(Faction.REVISIONISTS),
    CHAIN_LINK_ADDED(Faction.WEAVERS),
    CHAIN_COMPLETED(Faction.WEAVERS),
    CHAIN_BROKEN(Faction.WEAVERS),
    /** A Thread whose event resolved with another winner; never a step toward the objective and never a break. */
    CHAIN_LINK_MISSED(Faction.WEAVERS),
    DECLARED_OUTCOME_WON_WITH_RALLY(Faction.ACTIVISTS),
    DECLARED_OUTCOME_WON(Faction.ACTIVISTS),
    /** A recorded Rally-mode declaration whose event resolved with another outcome. */
    DECLARED_OUTCOME_MISSED_WITH_RALLY(Faction.ACTIVISTS),
    /** A recorded Momentum-mode declaration whose event resolved with another outcome. */
    DECLARED_OUTCOME_MISSED(Faction.ACTIVISTS),
    /** Retained for score history recorded under the earlier Expose rule. */
    @Deprecated
    EXPOSE_CHANGED_PLAYER_BEHAVIOR(Faction.ACTIVISTS),
    EXPOSE_SIGNATURE_REVEALED(Faction.ACTIVISTS),
    /**
     * A recorded Activist declaration, in either mode, void because its outcome was erased that era. A payment, never
     * a success: no objective step, no streak, no Momentum.
     */
    DECLARED_OUTCOME_VOIDED(Faction.ACTIVISTS),
    /** A locked Rewrite void because its outcome was erased that era; never a winning era. */
    SECRET_OUTCOME_VOIDED(Faction.REVISIONISTS),
    /** A writing expired by a shielded erasure that era; never a written resolution. */
    WRITTEN_OUTCOME_VOIDED(Faction.PROPHETS),
    /** A pending link whose outcome was erased that era, unconfirmed and unbroken; never chain growth. */
    CHAIN_LINK_VOIDED(Faction.WEAVERS),
    PARADOX_CASCADE_PENALTY(null),
    /** A player's Stabilize on an event that did not cascade; charged once per player and event. */
    PARADOX_STABILIZED(null),
    /**
     * A player's Detonate on an event that cascaded while Detonate contests Stabilize; charged once per player and
     * event, on top of the cascade penalty every player pays.
     */
    PARADOX_DETONATED(null);

    private final Faction faction;

    ScoreReason(Faction faction) {
        this.faction = faction;
    }

    public Faction faction() {
        return faction;
    }

    boolean belongsTo(Faction playerFaction) {
        return faction == null || faction == playerFaction;
    }
}
