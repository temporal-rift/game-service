package io.github.temporalrift.game;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.modulith.core.ApplicationModules;
import org.springframework.modulith.docs.Documenter;
import org.springframework.modulith.docs.Documenter.CanvasOptions;
import org.springframework.modulith.docs.Documenter.DiagramOptions;
import org.springframework.transaction.annotation.Transactional;

import io.github.temporalrift.game.shared.application.GameEraLimits;
import io.github.temporalrift.game.shared.domain.event.GameStarted;
import io.github.temporalrift.game.shared.domain.model.ActionMode;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.model.StandingsFormat;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;

@GameServiceIntegrationTest
class GameServiceApplicationIT {

    @Test
    @Transactional
    void editionIsAvailableBeforeGameStartCommits(
            @Autowired ApplicationEventPublisher events,
            @Autowired GameEditionRepository editions,
            @Autowired GameEraLimits limits) {
        var gameId = UUID.randomUUID();
        events.publishEvent(new GameStarted(
                gameId,
                UUID.randomUUID(),
                List.of(),
                3,
                30,
                GameStarted.VictoryRules.of(StandingsFormat.TOTAL, List.of(), false, 20),
                ActionMode.TWO_SLOT,
                ObjectiveMarkRules.FIVE_ERAS));

        assertThat(editions.find(gameId)).contains(ObjectiveMarkRules.FIVE_ERAS);
        assertThat(limits.maxEras(gameId)).isEqualTo(5);
    }

    @Test
    void contextLoads() {
        var modules = ApplicationModules.of(GameServiceApplication.class);

        modules.verify();
        assertThat(modules.getModuleByName("action"))
                .as("action module must be detected by Spring Modulith")
                .isPresent();

        new Documenter(modules)
                .writeModulesAsPlantUml(DiagramOptions.defaults())
                .writeIndividualModulesAsPlantUml(DiagramOptions.defaults())
                .writeModuleCanvases(CanvasOptions.defaults());
    }
}
