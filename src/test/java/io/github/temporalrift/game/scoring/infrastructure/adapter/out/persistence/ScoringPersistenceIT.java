package io.github.temporalrift.game.scoring.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.temporalrift.game.PersistenceIntegrationTest;
import io.github.temporalrift.game.scoring.domain.context.ChainScoringFact;
import io.github.temporalrift.game.scoring.domain.context.EraScoringContextNotFoundException;
import io.github.temporalrift.game.scoring.domain.context.ParadoxCascadeScoringFact;
import io.github.temporalrift.game.scoring.domain.context.PendingEraScoringCompletion;
import io.github.temporalrift.game.scoring.domain.context.PlayerFaction;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringEraCompletionRepository;
import io.github.temporalrift.game.shared.domain.event.EraActionFactsFinalized;
import io.github.temporalrift.game.shared.domain.model.Faction;

@PersistenceIntegrationTest
class ScoringPersistenceIT {

    @Autowired
    EraScoringContextRepository contextRepository;

    @Autowired
    ScoringEraCompletionRepository eraCompletionRepository;

    @Autowired
    ScoringContextChainFactJpaRepository chainFactJpaRepository;

    @Autowired
    ScoringContextCorruptCorrelationJpaRepository corruptCorrelationJpaRepository;

    @Test
    void getRequired_returnsPlayersAssembledFromUpsertedFactionAssignments() {
        var gameId = UUID.randomUUID();
        var player1 = UUID.randomUUID();
        var player2 = UUID.randomUUID();
        contextRepository.upsertPlayerFaction(gameId, player1, Faction.ERASERS);
        contextRepository.upsertPlayerFaction(gameId, player2, Faction.PROPHETS);

        var context = contextRepository.getRequired(gameId, 1);

        assertThat(context.players())
                .containsExactlyInAnyOrder(
                        new PlayerFaction(player1, Faction.ERASERS), new PlayerFaction(player2, Faction.PROPHETS));
    }

    @Test
    void getRequired_throwsEraScoringContextNotFoundExceptionWhenNoPlayersExist() {
        var gameId = UUID.randomUUID();

        assertThatThrownBy(() -> contextRepository.getRequired(gameId, 1))
                .isInstanceOf(EraScoringContextNotFoundException.class);
    }

    @Test
    void upsertPlayerFaction_replacesFactionOnSecondCallForSamePlayer() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        contextRepository.upsertPlayerFaction(gameId, playerId, Faction.ACTIVISTS);

        contextRepository.upsertPlayerFaction(gameId, playerId, Faction.WEAVERS);

        var context = contextRepository.getRequired(gameId, 1);
        assertThat(context.players()).containsExactly(new PlayerFaction(playerId, Faction.WEAVERS));
    }

    @Test
    void expectedOutcomeCount_returnsUpsertedValueAndReplacesOnSecondCall() {
        var gameId = UUID.randomUUID();
        contextRepository.upsertExpectedOutcomeCount(gameId, 3, 3);

        assertThat(contextRepository.expectedOutcomeCount(gameId, 3)).isEqualTo(3);

        contextRepository.upsertExpectedOutcomeCount(gameId, 3, 4);
        assertThat(contextRepository.expectedOutcomeCount(gameId, 3)).isEqualTo(4);
    }

    @Test
    void expectedOutcomeCount_throwsWhenNoExpectationRecorded() {
        var gameId = UUID.randomUUID();

        assertThatThrownBy(() -> contextRepository.expectedOutcomeCount(gameId, 1))
                .isInstanceOf(EraScoringContextNotFoundException.class);
    }

    @Test
    void getRequired_returnsChainFactsAndMarksThemConsumedExactlyOnce() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        contextRepository.upsertPlayerFaction(gameId, playerId, Faction.WEAVERS);

        var chainId = UUID.randomUUID();
        var chainFact = new ScoringContextChainFactJpaEntity();
        chainFact.setId(UUID.randomUUID());
        chainFact.setGameId(gameId);
        chainFact.setPlayerId(playerId);
        chainFact.setChainId(chainId);
        chainFact.setReason(ScoreReason.CHAIN_COMPLETED.name());
        chainFact.setEraNumber(5);
        chainFact.setConsumed(false);
        chainFactJpaRepository.save(chainFact);

        assertThat(contextRepository.getRequired(gameId, 1).chainFacts()).isEmpty();
        contextRepository.saveEraResolutionCompleted(
                new EraResolutionCompleted(gameId, 5, List.of(), List.of(chainFact.getId())));
        var firstContext = contextRepository.getRequired(gameId, 5);
        assertThat(firstContext.chainFacts())
                .containsExactly(new ChainScoringFact(playerId, chainId, ScoreReason.CHAIN_COMPLETED, 5));

        var secondContext = contextRepository.getRequired(gameId, 5);
        assertThat(secondContext.chainFacts()).isEmpty();
    }

    @Test
    void getRequired_returnsParadoxCascadeFactsAndMarksThemConsumedExactlyOnce() {
        var gameId = UUID.randomUUID();
        var playerId = UUID.randomUUID();
        contextRepository.upsertPlayerFaction(gameId, playerId, Faction.PROPHETS);

        var paradoxId = UUID.randomUUID();
        var affectedEventId = UUID.randomUUID();
        var detonatedByPlayerIds = List.of(UUID.randomUUID());
        contextRepository.recordParadoxCascadeFact(gameId, 5, paradoxId, affectedEventId, detonatedByPlayerIds);

        contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(
                gameId,
                5,
                List.of(new EraResolutionCompleted.TerminalResolution(
                        affectedEventId, 0, EraResolutionCompleted.TerminalState.CASCADED, null))));
        assertThat(contextRepository.getRequired(gameId, 1).paradoxCascadeFacts())
                .isEmpty();
        var firstContext = contextRepository.getRequired(gameId, 5);
        assertThat(firstContext.paradoxCascadeFacts())
                .containsExactly(new ParadoxCascadeScoringFact(paradoxId, affectedEventId, detonatedByPlayerIds, 5));

        var secondContext = contextRepository.getRequired(gameId, 5);
        assertThat(secondContext.paradoxCascadeFacts()).isEmpty();
    }

    @Test
    void recordCorruptCorrelation_insertsRowIdempotently() {
        var gameId = UUID.randomUUID();
        var correlation = new EraActionFactsFinalized.CorruptCorrelationFact(
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID());

        contextRepository.recordCorruptCorrelation(gameId, 2, correlation);
        contextRepository.recordCorruptCorrelation(gameId, 2, correlation);

        assertThat(corruptCorrelationJpaRepository.findAllByGameIdAndEraNumber(gameId, 2))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.getGameId()).isEqualTo(gameId);
                    assertThat(row.getEraNumber()).isEqualTo(2);
                    assertThat(row.getCorruptingPlayerId()).isEqualTo(correlation.corruptingPlayerId());
                    assertThat(row.getTargetPlayerId()).isEqualTo(correlation.targetPlayerId());
                    assertThat(row.getCardInstanceId()).isEqualTo(correlation.cardInstanceId());
                    assertThat(row.getTargetEventId()).isEqualTo(correlation.targetEventId());
                    assertThat(row.getSourceOutcomeId()).isEqualTo(correlation.sourceOutcomeId());
                    assertThat(row.getTargetOutcomeId()).isEqualTo(correlation.targetOutcomeId());
                    assertThat(row.getTookEffect()).isNull();
                });
    }

    @Test
    void recordCorruptCorrelation_acceptsNullSourceOutcome() {
        var gameId = UUID.randomUUID();
        var correlation = new EraActionFactsFinalized.CorruptCorrelationFact(
                UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), null, UUID.randomUUID());

        contextRepository.recordCorruptCorrelation(gameId, 2, correlation);

        assertThat(corruptCorrelationJpaRepository.findAllByGameIdAndEraNumber(gameId, 2))
                .singleElement()
                .satisfies(row -> assertThat(row.getSourceOutcomeId()).isNull());
    }

    @Test
    void findResolvedErasNotYetScored_returnsOnlyResolvedErasWithoutACompletionRow() {
        var scoredGame = UUID.randomUUID();
        var stuckGame = UUID.randomUUID();
        var unresolvedGame = UUID.randomUUID();
        contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(scoredGame, 1, List.of()));
        eraCompletionRepository.tryMarkScoringComplete(scoredGame, 1);
        contextRepository.saveEraResolutionCompleted(new EraResolutionCompleted(stuckGame, 1, List.of()));
        // unresolvedGame has no resolution barrier at all — must not appear either.

        var pending = contextRepository.findResolvedErasNotYetScored();

        assertThat(pending)
                .contains(new PendingEraScoringCompletion(stuckGame, 1))
                .noneMatch(entry -> entry.gameId().equals(scoredGame))
                .noneMatch(entry -> entry.gameId().equals(unresolvedGame));
    }
}
