package io.github.temporalrift.game.action.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.domain.port.out.ActivistEraStateRepository;
import io.github.temporalrift.game.action.domain.port.out.CampaignRules;
import io.github.temporalrift.game.shared.domain.model.ObjectiveState;
import io.github.temporalrift.game.shared.domain.port.out.ObjectiveStateRepository;

class CampaignOpeningTest {
    private final UUID game = UUID.randomUUID();
    private final UUID player = UUID.randomUUID();
    private final UUID event = UUID.randomUUID();
    private final UUID outcome = UUID.randomUUID();
    private final ObjectiveStateRepository states = mock(ObjectiveStateRepository.class);
    private final CampaignRules rules = mock(CampaignRules.class);
    private final ActivistMomentumEligibility eligibility =
            new ActivistMomentumEligibility(mock(ActivistEraStateRepository.class), states, rules);

    private void givenWeight(int weight) {
        var opening = new ObjectiveState.Opening(event, List.of(new ObjectiveState.Branch(outcome, weight, true)));
        when(states.findState(game))
                .thenReturn(Optional.of(
                        new ObjectiveState(2, List.of(), List.of(opening), new HashMap<>(), Set.of(player))));
    }

    @Test
    void campaignMustHaveEnoughRoomForBasePush() {
        when(rules.push()).thenReturn(10);
        when(rules.ceiling()).thenReturn(90);
        givenWeight(85);
        assertThatThrownBy(() -> eligibility.threshold(game, 2, event, outcome))
                .isInstanceOf(InvalidActionTargetException.class);
        when(rules.ceiling()).thenReturn(100);
        assertThat(eligibility.threshold(game, 2, event, outcome))
                .contains(new ActivistMomentumEligibility.Threshold(85, 95));
        givenWeight(40);
        assertThat(eligibility.threshold(game, 2, event, outcome))
                .contains(new ActivistMomentumEligibility.Threshold(40, 50));
    }

    @Test
    void onlyAnOwnImmediatelyPrecedingMarkEnablesMomentum() {
        givenWeight(40);
        assertThat(eligibility.isEligible(game, 2, player)).isTrue();
        assertThat(eligibility.isEligible(game, 2, UUID.randomUUID())).isFalse();
        assertThat(eligibility.isEligible(game, 3, player)).isFalse();
    }
}
