package io.github.temporalrift.game.contract;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.scoring.domain.port.out.ScoringGameVisibilityRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringPlayerRepository;
import io.github.temporalrift.game.scoring.domain.port.out.ScoringReadRepository;
import io.github.temporalrift.game.shared.domain.model.Faction;

/** The scoring module's persisted driven ports, one contract each. */
public final class ScoringPortContracts {

    private ScoringPortContracts() {}

    public interface ScoringGameVisibilityPortContract extends PortContract {

        @Test
        default void gameVisibility_factionsStayHiddenUntilRevealedAndRevealIsIdempotent() {
            var repository = port(ScoringGameVisibilityRepository.class);
            var gameId = UUID.randomUUID();

            assertThat(repository.areFactionsRevealed(gameId)).isFalse();
            repository.markFactionsRevealed(gameId);
            repository.markFactionsRevealed(gameId);

            assertThat(repository.areFactionsRevealed(gameId)).isTrue();
            assertThat(repository.areFactionsRevealed(UUID.randomUUID())).isFalse();
        }
    }

    public interface ScoringPlayerPortContract extends PortContract {

        @Test
        default void scoringPlayer_upsertKeepsOneParticipantAndRenames() {
            var repository = port(ScoringPlayerRepository.class);
            var gameId = UUID.randomUUID();
            var player = UUID.randomUUID();

            assertThat(repository.isParticipant(gameId, player)).isFalse();
            repository.upsertPlayer(gameId, player, "A".repeat(32), 1);
            repository.upsertPlayer(gameId, player, "Renamed", 2);

            assertThat(repository.isParticipant(gameId, player)).isTrue();
            assertThat(repository.isParticipant(gameId, UUID.randomUUID())).isFalse();
            assertThat(repository.seatNumbers(gameId)).containsExactly(Map.entry(player, 2));
        }
    }

    public interface ScoringReadPortContract extends PortContract {

        @Test
        default void scoringRead_preservesSeatOrderAndNamesBeforeAnyMarks() {
            var players = port(ScoringPlayerRepository.class);
            var read = port(ScoringReadRepository.class);
            var gameId = UUID.randomUUID();
            var first = UUID.randomUUID();
            var second = UUID.randomUUID();
            players.upsertPlayer(gameId, second, "Ben", 2);
            players.upsertPlayer(gameId, first, "Ada", 1);
            players.upsertPlayerFaction(gameId, first, Faction.PROPHETS);

            assertThat(read.objectiveRoster(gameId))
                    .containsExactly(
                            new ScoringReadRepository.RosterSeat(first, "Ada", Faction.PROPHETS),
                            new ScoringReadRepository.RosterSeat(second, "Ben", null));
            assertThat(read.objectiveRoster(UUID.randomUUID())).isEmpty();
        }
    }
}
