package io.github.temporalrift.game.action.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;

import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;

import io.github.temporalrift.game.action.domain.port.out.CampaignRules;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

@ExtendWith(MockitoExtension.class)
@DisplayName("ActivistMomentumEligibility")
class ActivistMomentumEligibilityTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final UUID PLAYER_ID = UUID.randomUUID();

    @Mock
    ObjectiveStateRepository states;

    ActivistMomentumEligibility eligibility;

    @BeforeEach
    void setUp() {
        eligibility = new ActivistMomentumEligibility(states, Mockito.mock(CampaignRules.class));
    }

    @Test
    @DisplayName("isEligible — era 1 — never eligible, without a lookup")
    void firstEraIsNeverEligible() {
        assertThat(eligibility.isEligible(GAME_ID, 1, PLAYER_ID)).isFalse();
        then(states).shouldHaveNoInteractions();
    }

    @Test
    void missingObjectiveStateCannotGrantMomentum() {
        given(states.findState(GAME_ID)).willReturn(Optional.empty());
        assertThat(eligibility.isEligible(GAME_ID, 2, PLAYER_ID)).isFalse();
    }
}
