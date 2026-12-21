package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;

import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

@Entity
@Table(name = "game")
class GameJpaEntity {

    @Id
    private UUID id;

    @Column(name = "lobby_id", nullable = false)
    private UUID lobbyId;

    @Column(name = "status", nullable = false)
    private String status;

    @Column(name = "era_counter", nullable = false)
    private int eraCounter;

    @Column(name = "collapse_pending", nullable = false)
    private boolean collapsePending;

    @Column(name = "resolution_applied_era", nullable = false)
    private int resolutionAppliedEra;

    @Column(name = "standings_format", nullable = false)
    private String standingsFormat;

    @Column(name = "action_mode", nullable = false)
    private String actionMode;

    @Enumerated(EnumType.STRING)
    @Column(name = "objective_mark_rules")
    private ObjectiveMarkRules objectiveMarkRules;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_cascaded_event", joinColumns = @JoinColumn(name = "game_id"))
    @Column(name = "event_id", nullable = false)
    private Set<UUID> cascadedEventIds = new HashSet<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_deck_entry", joinColumns = @JoinColumn(name = "game_id"))
    @Column(name = "event_id", nullable = false)
    @OrderColumn(name = "list_order")
    private List<UUID> eventDeck = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_pending_carry_over_entry", joinColumns = @JoinColumn(name = "game_id"))
    @OrderColumn(name = "list_order")
    private List<PendingCarryOverEventEmbeddable> pendingCarryOverEvents = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "game_drawn_event", joinColumns = @JoinColumn(name = "game_id"))
    private List<DrawnEventEmbeddable> drawnEvents = new ArrayList<>();

    protected GameJpaEntity() {}

    UUID getId() {
        return id;
    }

    void setId(UUID id) {
        this.id = id;
    }

    UUID getLobbyId() {
        return lobbyId;
    }

    void setLobbyId(UUID lobbyId) {
        this.lobbyId = lobbyId;
    }

    String getStatus() {
        return status;
    }

    void setStatus(String status) {
        this.status = status;
    }

    String getStandingsFormat() {
        return standingsFormat;
    }

    void setStandingsFormat(String standingsFormat) {
        this.standingsFormat = standingsFormat;
    }

    String getActionMode() {
        return actionMode;
    }

    void setActionMode(String actionMode) {
        this.actionMode = actionMode;
    }

    ObjectiveMarkRules getObjectiveMarkRules() {
        return objectiveMarkRules;
    }

    void setObjectiveMarkRules(ObjectiveMarkRules rules) {
        objectiveMarkRules = rules;
    }

    int getEraCounter() {
        return eraCounter;
    }

    void setEraCounter(int eraCounter) {
        this.eraCounter = eraCounter;
    }

    int getResolutionAppliedEra() {
        return resolutionAppliedEra;
    }

    void setResolutionAppliedEra(int resolutionAppliedEra) {
        this.resolutionAppliedEra = resolutionAppliedEra;
    }

    boolean isCollapsePending() {
        return collapsePending;
    }

    void setCollapsePending(boolean collapsePending) {
        this.collapsePending = collapsePending;
    }

    Set<UUID> getCascadedEventIds() {
        return cascadedEventIds;
    }

    void setCascadedEventIds(Set<UUID> cascadedEventIds) {
        this.cascadedEventIds = new HashSet<>(cascadedEventIds);
    }

    List<UUID> getEventDeck() {
        return eventDeck;
    }

    void setEventDeck(List<UUID> eventDeck) {
        this.eventDeck = new ArrayList<>(eventDeck);
    }

    List<PendingCarryOverEventEmbeddable> getPendingCarryOverEvents() {
        return pendingCarryOverEvents;
    }

    void setPendingCarryOverEvents(List<PendingCarryOverEventEmbeddable> pendingCarryOverEvents) {
        this.pendingCarryOverEvents = new ArrayList<>(pendingCarryOverEvents);
    }

    List<DrawnEventEmbeddable> getDrawnEvents() {
        return drawnEvents;
    }

    void setDrawnEvents(List<DrawnEventEmbeddable> drawnEvents) {
        this.drawnEvents = new ArrayList<>(drawnEvents);
    }
}
