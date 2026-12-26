package io.github.temporalrift.game.scoring.infrastructure.adapter.in.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import io.github.temporalrift.game.TestSecurityConfig;
import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoringGameNotFoundException;
import io.github.temporalrift.game.shared.domain.event.ObjectiveMarksBanked;
import io.github.temporalrift.game.shared.infrastructure.config.PlayerAuthenticationToken;
import io.github.temporalrift.game.shared.infrastructure.config.PlayerPrincipal;
import io.github.temporalrift.game.shared.infrastructure.config.SecurityConfig;

@WebMvcTest(ScoringController.class)
@Import({SecurityConfig.class, TestSecurityConfig.class})
class ScoringControllerIT {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();

    @Autowired
    MockMvc mockMvc;

    @MockitoBean
    GetScoresUseCase getScoresUseCase;

    @MockitoBean
    GetScoringHistoryUseCase getScoringHistoryUseCase;

    @Test
    void objectiveResponsesContainOnlyPublicMarks() throws Exception {
        var seat = new GetScoresUseCase.PlayerScoreRow(PLAYER_ID, "Ada", 1, null);
        given(getScoresUseCase.handle(any())).willReturn(new GetScoresUseCase.Result(GAME_ID, 1, List.of(seat)));
        var snapshot = new ObjectiveMarksBanked(GAME_ID, 1, List.of(new ObjectiveMarksBanked.Mark(PLAYER_ID, 1, 1)));
        given(getScoringHistoryUseCase.handle(any()))
                .willReturn(new GetScoringHistoryUseCase.Result(GAME_ID, List.of(snapshot)));

        mockMvc.perform(get("/api/v1/games/{gameId}/scores", GAME_ID).with(auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.scores[0].objectiveMarks").value(1))
                .andExpect(jsonPath("$.scores[0].playerName").value("Ada"))
                .andExpect(jsonPath("$.scores[0].score").doesNotExist())
                .andExpect(jsonPath("$.scores[0].faction").doesNotExist())
                .andExpect(jsonPath("$.scores[0].matchPoints").doesNotExist());
        mockMvc.perform(get("/api/v1/games/{gameId}/scores/history", GAME_ID).with(auth()))
                .andExpect(status().isOk())
                .andExpect(
                        jsonPath("$.objectiveMarkHistory[0].marks[0].playerId").value(PLAYER_ID.toString()))
                .andExpect(jsonPath("$.objectiveMarkHistory[0].marks[0].delta").value(1))
                .andExpect(jsonPath("$.objectiveMarkHistory[0].marks[0].total").value(1))
                .andExpect(jsonPath("$.history").doesNotExist())
                .andExpect(jsonPath("$..reason").doesNotExist())
                .andExpect(jsonPath("$..targetOutcomeId").doesNotExist());
    }

    private RequestPostProcessor auth() {
        return authentication(new PlayerAuthenticationToken(new PlayerPrincipal(PLAYER_ID)));
    }

    @Test
    @DisplayName("Given no JWT, when GET scores, then 401")
    void getScoresNoJwt() throws Exception {
        mockMvc.perform(get("/api/v1/games/{gameId}/scores", GAME_ID)).andExpect(status().isUnauthorized());
    }

    @Test
    void historyBeforeFirstSettlementIsAnEmptyArray() throws Exception {
        given(getScoringHistoryUseCase.handle(any()))
                .willReturn(new GetScoringHistoryUseCase.Result(GAME_ID, List.of()));
        mockMvc.perform(get("/api/v1/games/{gameId}/scores/history", GAME_ID).with(auth()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.objectiveMarkHistory").isArray())
                .andExpect(jsonPath("$.objectiveMarkHistory").isEmpty());
    }

    @Test
    void historyDeniesNonParticipants() throws Exception {
        given(getScoringHistoryUseCase.handle(any())).willThrow(new ScoringGameNotFoundException(GAME_ID));
        mockMvc.perform(get("/api/v1/games/{gameId}/scores/history", GAME_ID).with(auth()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("Given ScoringGameNotFoundException, when GET scores, then 404")
    void getScoresNotFound() throws Exception {
        given(getScoresUseCase.handle(any())).willThrow(new ScoringGameNotFoundException(GAME_ID));

        mockMvc.perform(get("/api/v1/games/{gameId}/scores", GAME_ID).with(auth()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("404-01"));
    }
}
