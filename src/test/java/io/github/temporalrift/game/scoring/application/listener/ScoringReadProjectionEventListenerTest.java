package io.github.temporalrift.game.scoring.application.listener;

import static org.mockito.BDDMockito.then;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.shared.domain.event.FactionAssigned;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

@ExtendWith(MockitoExtension.class)
class ScoringReadProjectionEventListenerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID LOBBY_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();

    @Mock
    ScoringPlayerRepository playerRepository;

    @InjectMocks
    ScoringReadProjectionEventListener listener;

    @Test
    void factionAssignmentDoesNotRequireTheRosterToArriveFirst() {
        listener.onFactionAssigned(new FactionAssigned(GAME_ID, PLAYER_ID, "WEAVERS"));
        then(playerRepository).should().upsertPlayerFaction(GAME_ID, PLAYER_ID, Faction.WEAVERS);
    }

    @Test
    @DisplayName("GameStarted — projects every roster name and its seat, from 1 in roster order")
    void onGameStarted_upsertsEveryRosterNameAndSeat() {
        var other = UUID.randomUUID();

        listener.onGameStarted(new GameStarted(
                GAME_ID,
                LOBBY_ID,
                List.of(new GameStarted.Player(PLAYER_ID, "Ada"), new GameStarted.Player(other, "Ben")),
                2,
                30,
                ActionMode.TWO_SLOT,
                ObjectiveMarkRules.FIVE_ERAS));

        then(playerRepository).should().upsertPlayer(GAME_ID, PLAYER_ID, "Ada", 1);
        then(playerRepository).should().upsertPlayer(GAME_ID, other, "Ben", 2);
    }
}
