package io.github.temporalrift.game.scoring.infrastructure.adapter.out.kafka;

import org.mapstruct.Mapper;

import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.EraStanding;
import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.EraStandingsUpdatedPayload;
import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.MatchPoints;
import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ScoreUpdate;
import io.github.temporalrift.asyncapi.scoringevents.GeneratedChannelContract.ScoresUpdatedPayload;
import io.github.temporalrift.game.scoring.domain.placement.EraStandingsUpdated;
import io.github.temporalrift.game.shared.domain.event.ScoresUpdated;

@Mapper(componentModel = "spring")
interface ScoringEventWireMapper {

    ScoresUpdatedPayload toWire(ScoresUpdated event);

    ScoreUpdate toWire(ScoresUpdated.ScoreUpdate update);

    EraStandingsUpdatedPayload toWire(EraStandingsUpdated event);

    EraStanding toWire(io.github.temporalrift.game.scoring.domain.placement.EraStanding standing);

    MatchPoints toWire(io.github.temporalrift.game.shared.domain.model.MatchPoints matchPoints);
}
