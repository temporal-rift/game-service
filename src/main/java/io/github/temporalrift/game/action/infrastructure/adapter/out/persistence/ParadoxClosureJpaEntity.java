package io.github.temporalrift.game.action.infrastructure.adapter.out.persistence;

import jakarta.persistence.Entity;
import jakarta.persistence.Table;

import io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence.GameEraScopedJpaEntity;

@Entity
@Table(name = "paradox_resolution_closure")
class ParadoxClosureJpaEntity extends GameEraScopedJpaEntity {
    protected ParadoxClosureJpaEntity() {}
}
