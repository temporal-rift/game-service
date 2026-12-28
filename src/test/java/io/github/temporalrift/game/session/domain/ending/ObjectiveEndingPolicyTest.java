package io.github.temporalrift.game.session.domain.ending;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.temporalrift.game.session.domain.event.TimelineStabilized.PlayerFactionResult;
import io.github.temporalrift.game.session.domain.lobby.ConnectionStatus;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyConfig;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.shared.domain.event.ObjectiveEraSettled;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked.Mark;
import io.github.temporalrift.game.shared.domain.model.Faction;
import io.github.temporalrift.game.shared.domain.model.ObjectiveLedger;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;

class ObjectiveEndingPolicyTest {
    private final UUID game = UUID.randomUUID();
    private final UUID leader = UUID.randomUUID();
    private final UUID trailer = UUID.randomUUID();
    private final UUID abandoned = UUID.randomUUID();
    private final List<UUID> seats = List.of(leader, trailer, abandoned);
    private final ObjectiveMarkRules rules = ObjectiveMarkRules.FIVE_ERAS;

    @ParameterizedTest
    @CsvSource({"3,2", "4,1"})
    void ranksOnlyContendersAfterFinalBank(int leading, int trailing) {
        var players = List.of(
                new LobbyPlayer(leader, "A", Faction.ERASERS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(trailer, "B", Faction.ACTIVISTS, Instant.EPOCH, ConnectionStatus.CONNECTED),
                new LobbyPlayer(abandoned, "C", Faction.PROPHETS, Instant.EPOCH, ConnectionStatus.ABANDONED));
        var lobby = new Lobby(
                UUID.randomUUID(),
                game,
                leader,
                players,
                new LobbyConfig("JOIN", 3, 5, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC)));
        var ledger = new ObjectiveLedger(List.of());
        for (int era = 1; era <= 4; era++) {
            var recipients = new HashSet<>(seats);
            if (era > leading) {
                recipients.remove(leader);
            }
            if (era > trailing) {
                recipients.remove(trailer);
            }
            ledger = ledger.bank(new ObjectiveEraSettled(game, era, 0, seats, recipients), rules);
        }
        var finalLedger = ledger.bank(new ObjectiveEraSettled(game, 5, 0, seats, Set.of(trailer)), rules);
        var snapshot = finalLedger.history().getLast();
        assertThat(snapshot.marks())
                .containsExactly(
                        new Mark(leader, 0, leading), new Mark(trailer, 1, trailing + 1), new Mark(abandoned, 0, 4));
        assertThat(ledger.total(trailer)).isEqualTo(trailing);
        var result = ObjectiveEndingPolicy.stabilize(snapshot, lobby);
        var expected = leading == 3 ? List.of(leader, trailer) : List.of(leader);
        assertThat(result.winners()).extracting(PlayerFactionResult::playerId).containsExactlyElementsOf(expected);
    }

    @Test
    void rejectsGapsAndRosterChanges() {
        var first = new ObjectiveEraSettled(game, 1, 0, seats, Set.of());
        var ledger = new ObjectiveLedger(List.of()).bank(first, rules);
        var gap = new ObjectiveEraSettled(game, 3, 0, seats, Set.of());
        var changed = new ObjectiveEraSettled(game, 2, 0, seats.reversed(), Set.of());
        assertThatThrownBy(() -> ledger.bank(gap, rules)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ledger.bank(changed, rules)).isInstanceOf(IllegalStateException.class);
    }
}
