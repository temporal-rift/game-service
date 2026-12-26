package io.github.temporalrift.game.scoring.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringGameVisibilityRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository.RosterSeat;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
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
    private ObjectiveLedgerRepository ledgers;

    @InjectMocks
    GetScoresQueryHandler handler;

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
        assertThat(result.scores()).allSatisfy(row -> assertThat(row.faction()).isNull());
    }

    @Test
    void beforeFirstSettlementAllSeatsHaveZeroMarks() {
        authorize(PLAYER_1);
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of())));
        given(scoringReadRepository.objectiveRoster(GAME_ID)).willReturn(rows());
        given(visibilityRepository.areFactionsRevealed(GAME_ID)).willReturn(true);
        var result = handler.handle(new GetScoresUseCase.Query(GAME_ID, PLAYER_1));
        assertThat(result.eraNumber()).isZero();
        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::objectiveMarks)
                .containsExactly(0, 0, 0);
        assertThat(result.scores())
                .extracting(GetScoresUseCase.PlayerScoreRow::faction)
                .containsExactly(Faction.ERASERS, Faction.PROPHETS, Faction.WEAVERS);
    }

    @Test
    void missingLedgerDoesNotReturnAnInventedScore() {
        authorize(PLAYER_1);
        var query = new GetScoresUseCase.Query(GAME_ID, PLAYER_1);
        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));
        then(scoringReadRepository).shouldHaveNoInteractions();
    }

    @Test
    void missingRosterCannotProduceAnEmptyResponse() {
        authorize(PLAYER_1);
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of())));
        var query = new GetScoresUseCase.Query(GAME_ID, PLAYER_1);
        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));
    }

    @Test
    @DisplayName("non-participant — returns the same not-found denial without reading scores")
    void handle_nonParticipant_throwsWithoutReadingScores() {
        given(scoringPlayerRepository.isParticipant(GAME_ID, PLAYER_3)).willReturn(false);
        var query = new GetScoresUseCase.Query(GAME_ID, PLAYER_3);

        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));

        then(ledgers).shouldHaveNoInteractions();
        then(scoringReadRepository).shouldHaveNoInteractions();
    }

    private void authorize(UUID playerId) {
        given(scoringPlayerRepository.isParticipant(GAME_ID, playerId)).willReturn(true);
    }

    private static List<RosterSeat> rows() {
        return List.of(
                new RosterSeat(PLAYER_1, "Ada", Faction.ERASERS),
                new RosterSeat(PLAYER_2, "Bo", Faction.PROPHETS),
                new RosterSeat(PLAYER_3, "Cy", Faction.WEAVERS));
    }
}
