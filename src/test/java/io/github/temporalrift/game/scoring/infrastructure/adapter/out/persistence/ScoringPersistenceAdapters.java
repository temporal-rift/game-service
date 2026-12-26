package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** The adapters are package-private, so the shared persistence test configuration reaches them through here. */
@TestConfiguration(proxyBeanMethods = false)
@Import({
    ScoringGameVisibilityRepositoryAdapter.class,
    ScoringPlayerRepositoryAdapter.class,
    ScoringReadRepositoryAdapter.class
})
public class ScoringPersistenceAdapters {}
