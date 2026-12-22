package io.github.temporalrift.game.scoring.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.domain.placement.GameStandingsRules;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.EraStandingRepository;
import io.github.temporalrift.game.scoring.domain.port.out.GameStandingsRulesRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringGameVisibilityRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository.CurrentScoreRow;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.MatchPoints;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@ExtendWith(MockitoExtension.class)
class GetScoresQueryHandlerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();
    static final UUID PLAYER_3 = UUID.randomUUID();

    @Mock
    ScoringReadRepository scoringReadRepository;

    @Mock
    ScoringGameVisibilityRepository visibilityRepository;

    @Mock
    ScoringPlayerRepository scoringPlayerRepository;

    @Mock
    EraStandingRepository eraStandingRepository;

    @Mock
    GameStandingsRulesRepository standingsRules;

    @Mock
    private ObjectiveLedgerRepository ledgers;

    @InjectMocks
    GetScoresQueryHandler handler;

    static final GameStandingsRules PLACEMENT = new GameStandingsRules(StandingsFormat.ERA_PLACEMENT, List.of(2, 1));

    @Test
    void objectiveModeReadsOnlyBankedSnapshots() {
        authorize(PLAYER_1);
        var snapshot = new ObjectiveMarksBanked(
                GAME_ID, 1, List.of(new Mark(PLAYER_1, 1, 1), new Mark(PLAYER_2, 0, 0), new Mark(PLAYER_3, 1, 1)));
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of(snapshot))));
        given(scoringReadRepository.objectiveRoster(GAME_ID)).willReturn(rows());
        var result = handler.handle(new GetScoresUseCase.Query(GAME_ID, PLAYER_1));
        assertThat(result.eraNumber()).isEqualTo(1);
        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::objectiveMarks)
                .containsExactly(1, 0, 1);
        assertThat(result.scores()).allSatisfy(row -> {
            assertThat(row.score()).isZero();
            assertThat(row.faction()).isNull();
            assertThat(row.matchPoints()).isNull();
        });
        then(eraStandingRepository).shouldHaveNoInteractions();
    }

    @BeforeEach
    void rankByTotalUnlessStubbed() {
        lenient().when(standingsRules.find(any())).thenReturn(GameStandingsRules.TOTAL);
    }

    @Test
    @DisplayName("factions hidden — every score row returns faction null, in repository order")
    void handle_factionsHidden_returnsNullFactions() {
        authorize(PLAYER_1);
        given(scoringReadRepository.findCurrentScores(GAME_ID)).willReturn(rows());
        given(visibilityRepository.areFactionsRevealed(GAME_ID)).willReturn(false);

        var result = handler.handle(new GetScoresUseCase.Query(GAME_ID, PLAYER_1));

        assertThat(result.gameId()).isEqualTo(GAME_ID);
        assertThat(result.eraNumber()).isEqualTo(2);
        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::playerId)
                .containsExactly(PLAYER_1, PLAYER_2, PLAYER_3);
        assertThat(result.scores()).allSatisfy(row -> assertThat(row.faction()).isNull());
        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::playerName)
                .containsExactly("Ada", "Bo", "Cy");
    }

    @Test
    @DisplayName("factions revealed — each row carries its stored faction")
    void handle_factionsRevealed_returnsStoredFactions() {
        authorize(PLAYER_1);
        given(scoringReadRepository.findCurrentScores(GAME_ID)).willReturn(rows());
        given(visibilityRepository.areFactionsRevealed(GAME_ID)).willReturn(true);

        var result = handler.handle(new GetScoresUseCase.Query(GAME_ID, PLAYER_1));

        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::faction)
                .containsExactly(Faction.ERASERS, Faction.PROPHETS, Faction.WEAVERS);
    }

    @Test
    @DisplayName("era placement — each row carries its match points, zero for a seat not yet placed")
    void handle_eraPlacement_addsMatchPoints() {
        authorize(PLAYER_1);
        given(scoringReadRepository.findCurrentScores(GAME_ID)).willReturn(rows());
        given(standingsRules.find(GAME_ID)).willReturn(PLACEMENT);
        given(eraStandingRepository.latestMatchPoints(GAME_ID))
                .willReturn(Map.of(PLAYER_1, new MatchPoints(5, 2), PLAYER_2, MatchPoints.of(1)));

        var result = handler.handle(new GetScoresUseCase.Query(GAME_ID, PLAYER_1));

        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::matchPoints)
                .containsExactly(new MatchPoints(5, 2), MatchPoints.of(1), MatchPoints.ZERO);
    }

    @Test
    @DisplayName("total format — rows carry no match points")
    void handle_total_omitsMatchPoints() {
        authorize(PLAYER_1);
        given(scoringReadRepository.findCurrentScores(GAME_ID)).willReturn(rows());
        given(standingsRules.find(GAME_ID)).willReturn(GameStandingsRules.TOTAL);

        var result = handler.handle(new GetScoresUseCase.Query(GAME_ID, PLAYER_1));

        assertThat(result.scores())
                .hasSize(3)
                .allSatisfy(row -> assertThat(row.matchPoints()).isNull());
        then(eraStandingRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("no scores persisted — throws ScoringGameNotFoundException")
    void handle_noScores_throws() {
        authorize(PLAYER_1);
        given(scoringReadRepository.findCurrentScores(GAME_ID)).willReturn(List.of());
        var query = new GetScoresUseCase.Query(GAME_ID, PLAYER_1);

        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));
    }

    @Test
    @DisplayName("non-participant — returns the same not-found denial without reading scores")
    void handle_nonParticipant_throwsWithoutReadingScores() {
        given(scoringPlayerRepository.isParticipant(GAME_ID, PLAYER_3)).willReturn(false);
        var query = new GetScoresUseCase.Query(GAME_ID, PLAYER_3);

        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));

        then(scoringReadRepository).should(never()).findCurrentScores(GAME_ID);
    }

    private void authorize(UUID playerId) {
        given(scoringPlayerRepository.isParticipant(GAME_ID, playerId)).willReturn(true);
    }

    private static List<CurrentScoreRow> rows() {
        return List.of(
                new CurrentScoreRow(GAME_ID, 2, PLAYER_1, "Ada", 12, Faction.ERASERS),
                new CurrentScoreRow(GAME_ID, 2, PLAYER_2, "Bo", 8, Faction.PROPHETS),
                new CurrentScoreRow(GAME_ID, 2, PLAYER_3, "Cy", 6, Faction.WEAVERS));
    }
}
