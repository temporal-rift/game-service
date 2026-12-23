package io.github.temporalrift.game.shared.infrastructure.adapter.out.persistence;

import java.util.Objects;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;

@Component
class ProcessedEventRepositoryAdapter implements ProcessedEventRepository {

    private final ProcessedEventJpaRepository jpaRepository;

    ProcessedEventRepositoryAdapter(ProcessedEventJpaRepository jpaRepository) {
        this.jpaRepository = jpaRepository;
    }

    @Override
    public boolean hasProcessed(UUID eventId, String consumer) {
        return jpaRepository.existsById(new ProcessedEventJpaEntity.ProcessedEventKey(eventId, consumer));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean tryMarkProcessed(UUID eventId, String consumer) {
        return jpaRepository.insertIfAbsent(Objects.requireNonNull(eventId), Objects.requireNonNull(consumer)) == 1;
    }
}
