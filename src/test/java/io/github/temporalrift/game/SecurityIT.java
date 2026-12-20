package io.github.temporalrift.game;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import io.github.temporalrift.game.action.application.port.in.DeclineDeclarationUseCase;
import io.github.temporalrift.game.action.application.port.in.RecordActivistDeclarationUseCase;
import io.github.temporalrift.game.action.application.port.in.SelectHandUseCase;
import io.github.temporalrift.game.action.application.port.in.SubmitParadoxResolutionUseCase;
import io.github.temporalrift.game.action.application.port.in.SubmitRoundActionUseCase;
import io.github.temporalrift.game.action.application.port.in.SubmitRoundPlanUseCase;
import io.github.temporalrift.game.scoring.application.port.in.GetScoresUseCase;
import io.github.temporalrift.game.scoring.application.port.in.GetScoringHistoryUseCase;
import io.github.temporalrift.game.session.application.port.in.CreateLobbyUseCase;
import io.github.temporalrift.game.session.application.port.in.GetGameStateUseCase;
import io.github.temporalrift.game.session.application.port.in.GetLobbyUseCase;
import io.github.temporalrift.game.session.application.port.in.JoinLobbyUseCase;
import io.github.temporalrift.game.session.application.port.in.LeaveLobbyUseCase;
import io.github.temporalrift.game.session.application.port.in.StartGameUseCase;
import io.github.temporalrift.game.shared.infrastructure.config.SecurityConfig;

@WebMvcTest
@Import({SecurityConfig.class, TestSecurityConfig.class})
class SecurityIT {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private SubmitRoundActionUseCase submitRoundActionUseCase;

    @MockitoBean
    private SubmitRoundPlanUseCase submitRoundPlanUseCase;

    @MockitoBean
    private SubmitParadoxResolutionUseCase submitParadoxResolutionUseCase;

    @MockitoBean
    private RecordActivistDeclarationUseCase recordActivistDeclarationUseCase;

    @MockitoBean
    private DeclineDeclarationUseCase declineDeclarationUseCase;

    @MockitoBean
    private SelectHandUseCase selectHandUseCase;

    @MockitoBean
    private CreateLobbyUseCase createLobbyUseCase;

    @MockitoBean
    private JoinLobbyUseCase joinLobbyUseCase;

    @MockitoBean
    private LeaveLobbyUseCase leaveLobbyUseCase;

    @MockitoBean
    private StartGameUseCase startGameUseCase;

    @MockitoBean
    private GetGameStateUseCase getGameStateUseCase;

    @MockitoBean
    private GetLobbyUseCase getLobbyUseCase;

    @MockitoBean
    private GetScoresUseCase getScoresUseCase;

    @MockitoBean
    private GetScoringHistoryUseCase getScoringHistoryUseCase;

    @Test
    @DisplayName("Given no Authorization header, when /api/v1 called, then returns 401 with problem details")
    void givenNoAuthorizationHeader_whenApiEndpointCalled_thenReturns401WithProblemDetails() throws Exception {
        mockMvc.perform(get("/api/v1/games/00000000-0000-0000-0000-000000000001"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
    }

    @Test
    @DisplayName("Given no Authorization header, when a declaration decline is requested, then returns 401")
    void givenNoAuthorizationHeader_whenDeclarationDeclined_thenRejectsBeforeInvokingUseCase() throws Exception {
        mockMvc.perform(post("/api/v1/games/00000000-0000-0000-0000-000000000001/eras/1/declarations/decline"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
        verifyNoInteractions(declineDeclarationUseCase);
    }

    @Test
    void givenNoAuthorizationHeader_whenRoundPlanSubmitted_thenRejectsBeforeInvokingUseCase() throws Exception {
        mockMvc.perform(post("/api/v1/games/00000000-0000-0000-0000-000000000001/eras/1/rounds/1/plan")
                        .contentType("application/json")
                        .content("{\"planId\":\"00000000-0000-0000-0000-000000000002\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"));
        verifyNoInteractions(submitRoundPlanUseCase);
    }
}
