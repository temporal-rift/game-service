package io.github.temporalrift.game.session.domain.ending;

import java.util.ArrayList;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.github.temporalrift.game.session.domain.event.TimelineStabilized;
import io.github.temporalrift.game.session.domain.event.TimelineStabilized.PlayerFactionResult;
import io.github.temporalrift.game.session.domain.lobby.Lobby;
import io.github.temporalrift.game.session.domain.lobby.LobbyPlayer;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;

public final class ObjectiveEndingPolicy {
    private ObjectiveEndingPolicy() {}

    public static TimelineStabilized stabilize(ObjectiveMarksBanked banked, Lobby lobby) {
        var players =
                lobby.currentPlayers().stream().collect(Collectors.toMap(LobbyPlayer::playerId, Function.identity()));
        var highest = banked.marks().stream()
                .filter(mark -> !lobby.isAbandoned(mark.playerId()))
                .mapToInt(ObjectiveMarksBanked.Mark::total)
                .max()
                .orElseThrow();
        var winners = new ArrayList<PlayerFactionResult>();
        var losers = new ArrayList<PlayerFactionResult>();
        for (var mark : banked.marks()) {
            var player = players.get(mark.playerId());
            var result =
                    new PlayerFactionResult(player.playerId(), player.faction().name(), null);
            if (!player.abandoned() && mark.total() == highest) {
                winners.add(result);
            } else {
                losers.add(result);
            }
        }
        return new TimelineStabilized(banked.gameId(), winners, losers);
    }
}
