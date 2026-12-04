package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;

/** The adapters are package-private, so the shared persistence test configuration reaches them through here. */
@TestConfiguration(proxyBeanMethods = false)
@Import({
    EraPlacementRepositoryAdapter.class,
    GameStandingsRulesRepositoryAdapter.class,
    EraScoringContextRepositoryAdapter.class,
    EraScoringContextLoader.class,
    EraScoringFactRecorder.class,
    EraResolutionBarrierStore.class,
    TargetedActionResolver.class,
    CorruptCorrelationStore.class,
    ActionFactWriter.class,
    PlayerScoreRepositoryAdapter.class,
    RevisionistExposureRepositoryAdapter.class,
    ScoringEraCompletionRepositoryAdapter.class,
    ScoringGameVisibilityRepositoryAdapter.class,
    ScoringExecutionProbe.class,
    ScoringPlayerRepositoryAdapter.class,
    ScoringReadRepositoryAdapter.class,
    TimelineOutcomeInboxRepositoryAdapter.class
})
public class ScoringPersistenceAdapters {}
