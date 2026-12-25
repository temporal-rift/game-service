package io.github.temporalrift.game.session.infrastructure.adapter.out.persistence;

import java.util.ArrayList;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;

import io.github.temporalrift.game.session.domain.game.Game;
import io.github.temporalrift.game.session.domain.game.GameProgress;
import io.github.temporalrift.game.session.domain.game.GameStatus;
import io.github.temporalrift.game.session.domain.port.out.GameRepository;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;

@Component
class GameRepositoryAdapter implements GameRepository {

    private final GameJpaRepository jpaRepository;

    GameRepositoryAdapter(GameJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public Game save(Game game) {
        jpaRepository.save(toEntity(game));
        return game;
    }

    @Override
    public Optional<Game> findById(UUID id) {
        return jpaRepository.findById(id).map(this::toDomain);
    }

    @Override
    public boolean hasIncompatibleActiveGame() {
        var active = GameStatus.IN_PROGRESS.name();
        return jpaRepository.existsByStatusAndActionMode(active, ActionMode.SINGLE_SLOT.name())
                || jpaRepository.existsByStatusAndObjectiveMarkRulesIsNull(active);
    }

    @Override
    public Optional<Game> findByIdWithLock(UUID id) {
        return jpaRepository.findLockedById(id).map(this::toDomain);
    }

    private GameJpaEntity toEntity(Game game) {
        var entity = new GameJpaEntity();
        entity.setId(game.id());
        entity.setLobbyId(game.lobbyId());
        entity.setStatus(game.status().name());
        entity.setStandingsFormat(game.standingsFormat().name());
        entity.setActionMode(game.actionMode().name());
        entity.setObjectiveMarkRules(game.objectiveMarkRules());
        entity.setEraCounter(game.eraCounter());
        entity.setCollapsePending(game.collapsePending());
        entity.setResolutionAppliedEra(game.resolutionAppliedEra());
        entity.setCascadedEventIds(game.cascadedEventIds());
        entity.setEventDeck(new ArrayList<>(game.eventDeck()));
        entity.setPendingCarryOverEvents(game.pendingCarryOverEvents().stream()
                .map(PendingCarryOverEventEmbeddable::fromDomain)
                .toList());
        entity.setDrawnEvents(game.drawnEvents().entrySet().stream()
                .map(e -> DrawnEventEmbeddable.of(e.getKey(), e.getValue()))
                .toList());
        return entity;
    }

    private Game toDomain(GameJpaEntity entity) {
        return Game.reconstitute(
                entity.getId(),
                entity.getLobbyId(),
                new ArrayList<>(entity.getEventDeck()),
                new GameProgress(
                        entity.getEraCounter(),
                        entity.getCascadedEventIds(),
                        entity.isCollapsePending(),
                        entity.getPendingCarryOverEvents().stream()
                                .map(PendingCarryOverEventEmbeddable::toDomain)
                                .toList(),
                        entity.getDrawnEvents().stream()
                                .collect(Collectors.toMap(
                                        DrawnEventEmbeddable::eventId, DrawnEventEmbeddable::toDrawnFutureEvent)),
                        GameStatus.valueOf(entity.getStatus()),
                        entity.getResolutionAppliedEra(),
                        StandingsFormat.valueOf(entity.getStandingsFormat()),
                        ActionMode.valueOf(entity.getActionMode()),
                        entity.getObjectiveMarkRules()));
    }
}
