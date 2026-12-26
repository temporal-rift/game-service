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

import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveLedgerRepository;

@ExtendWith(MockitoExtension.class)
class GetScoringHistoryQueryHandlerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_1 = UUID.randomUUID();
    static final UUID PLAYER_2 = UUID.randomUUID();

    @Mock
    ScoringPlayerRepository scoringPlayerRepository;

    @Mock
    private ObjectiveLedgerRepository ledgers;

    @InjectMocks
    GetScoringHistoryQueryHandler handler;

    @Test
    void objectiveModeReadsOnlyBankedSnapshots() {
        authorize(PLAYER_1);
        var snapshot = new ObjectiveMarksBanked(
                GAME_ID,
                1,
                List.of(new Mark(PLAYER_1, 1, 1), new Mark(PLAYER_2, 0, 0), new Mark(UUID.randomUUID(), 1, 1)));
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of(snapshot))));
        var result = handler.handle(new GetScoringHistoryUseCase.Query(GAME_ID, PLAYER_1));
        assertThat(result.objectiveMarkHistory()).containsExactly(snapshot);
    }

    @Test
    void historyIsEmptyBeforeTheFirstSettlement() {
        authorize(PLAYER_1);
        given(ledgers.findLedger(GAME_ID)).willReturn(Optional.of(new ObjectiveLedger(List.of())));
        var result = handler.handle(new GetScoringHistoryUseCase.Query(GAME_ID, PLAYER_1));
        assertThat(result.objectiveMarkHistory()).isEmpty();
    }

    @Test
    void missingLedgerIsNotAnEmptyHistory() {
        authorize(PLAYER_1);
        var query = new GetScoringHistoryUseCase.Query(GAME_ID, PLAYER_1);
        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));
    }

    @Test
    @DisplayName("non-participant — returns the same not-found denial without reading history")
    void handle_nonParticipant_throwsWithoutReadingHistory() {
        given(scoringPlayerRepository.isParticipant(GAME_ID, PLAYER_2)).willReturn(false);
        var query = new GetScoringHistoryUseCase.Query(GAME_ID, PLAYER_2);

        assertThatExceptionOfType(ScoringGameNotFoundException.class).isThrownBy(() -> handler.handle(query));

        then(ledgers).shouldHaveNoInteractions();
    }

    private void authorize(UUID playerId) {
        given(scoringPlayerRepository.isParticipant(GAME_ID, playerId)).willReturn(true);
    }
}
