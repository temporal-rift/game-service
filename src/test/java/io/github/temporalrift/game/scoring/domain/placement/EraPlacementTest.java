package io.github.temporalrift.game.scoring.domain.placement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.shared.domain.model.MatchPoints;

class EraPlacementTest {

    static final UUID A = UUID.fromString("00000000-0000-0000-0000-00000000000a");
    static final UUID B = UUID.fromString("00000000-0000-0000-0000-00000000000b");
    static final UUID C = UUID.fromString("00000000-0000-0000-0000-00000000000c");
    static final UUID D = UUID.fromString("00000000-0000-0000-0000-00000000000d");

    @Test
    void tiedSeatsShareTheMeanOfTheirPlacesAndAZeroScoreIsIneligible() {
        var standings = EraPlacement.place(
                List.of(seat(A, 1, 6), seat(B, 2, 3), seat(C, 3, 3), seat(D, 4, 0)), List.of(2, 1), Map.of());

        assertThat(standings)
                .extracting(EraStanding::playerId, EraStanding::eligible, EraStanding::eraAward)
                .containsExactly(
                        tuple(A, true, MatchPoints.of(2)),
                        tuple(B, true, new MatchPoints(1, 2)),
                        tuple(C, true, new MatchPoints(1, 2)),
                        tuple(D, false, MatchPoints.ZERO));
    }

    @Test
    void aThreeWayTieForFirstSharesTheFirstThreeAwards() {
        var standings =
                EraPlacement.place(List.of(seat(A, 1, 5), seat(B, 2, 5), seat(C, 3, 5)), List.of(2, 1), Map.of());

        assertThat(standings).extracting(EraStanding::eraAward).containsOnly(MatchPoints.of(1));
    }

    @Test
    void anAbandonedSeatIsIneligibleWhateverItScored() {
        var standings = EraPlacement.place(
                List.of(new EraPlacement.Seat(A, 1, 9, true), seat(B, 2, 1)), List.of(2, 1), Map.of());

        assertThat(standings)
                .extracting(EraStanding::playerId, EraStanding::eligible, EraStanding::eraAward)
                .containsExactly(tuple(A, false, MatchPoints.ZERO), tuple(B, true, MatchPoints.of(2)));
    }

    @Test
    void matchPointsAddTheAwardToTheSeatsEarlierTotalExactly() {
        var standings = EraPlacement.place(
                List.of(seat(A, 1, 4), seat(B, 2, 4), seat(C, 3, 4), seat(D, 4, 4)),
                List.of(1, 0),
                Map.of(A, new MatchPoints(1, 3)));

        assertThat(standings.getFirst().eraAward()).isEqualTo(new MatchPoints(1, 4));
        assertThat(standings.getFirst().matchPoints()).isEqualTo(new MatchPoints(7, 12));
        assertThat(standings.get(1).matchPoints()).isEqualTo(new MatchPoints(1, 4));
    }

    @Test
    void standingsFollowSeatOrderWithUnknownSeatsLast() {
        var standings = EraPlacement.place(
                List.of(new EraPlacement.Seat(B, null, 1, false), seat(C, 2, 3), seat(A, 1, 2)),
                List.of(2, 1),
                Map.of());

        assertThat(standings).extracting(EraStanding::playerId).containsExactly(A, C, B);
    }

    private static EraPlacement.Seat seat(UUID playerId, int seatNumber, int eraScore) {
        return new EraPlacement.Seat(playerId, seatNumber, eraScore, false);
    }
}
