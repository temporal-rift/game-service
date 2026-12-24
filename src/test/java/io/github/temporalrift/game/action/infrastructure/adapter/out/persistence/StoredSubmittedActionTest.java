package io.github.temporalrift.game.action.infrastructure.adapter.out.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import io.github.temporalrift.game.action.domain.actionround.SubmittedAction;
import io.github.temporalrift.game.shared.domain.model.CardCategory;
import io.github.temporalrift.game.shared.domain.model.CardGrade;
import io.github.temporalrift.game.shared.domain.model.CardType;

class StoredSubmittedActionTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void toDomainRejectsUnknownStoredActionType() {
        var stored =
                new StoredSubmittedAction("UNKNOWN", UUID.randomUUID(), null, null, null, null, null, null, null, null);

        assertThatThrownBy(stored::toDomain)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Unknown submitted action type: UNKNOWN");
    }

    @Test
    void scanTargetListSurvivesJsonRoundTripAndDomainRehydration() throws Exception {
        var eventIds = List.of(UUID.randomUUID(), UUID.randomUUID());
        var action = new SubmittedAction.CardAction(
                UUID.randomUUID(),
                UUID.randomUUID(),
                CardType.SCAN,
                CardGrade.II,
                null,
                eventIds,
                null,
                null,
                null,
                null,
                null);

        var stored = StoredSubmittedAction.fromDomain(action);
        var json = objectMapper.writeValueAsString(stored);
        var rehydrated =
                objectMapper.readValue(json, StoredSubmittedAction.class).toDomain();

        assertThat(rehydrated).isEqualTo(action);
        assertThat(json).contains("targetEventIds");
    }

    @Test
    void decoyDisguiseSurvivesJsonRoundTripAndDomainRehydration() throws Exception {
        var action = new SubmittedAction.CardAction(
                UUID.randomUUID(),
                UUID.randomUUID(),
                CardType.DECOY,
                CardGrade.I,
                null,
                null,
                null,
                null,
                null,
                null,
                CardCategory.PARADOX);

        var json = objectMapper.writeValueAsString(StoredSubmittedAction.fromDomain(action));
        var rehydrated =
                objectMapper.readValue(json, StoredSubmittedAction.class).toDomain();

        assertThat(rehydrated).isEqualTo(action);
    }

    @Test
    void decoyRequiresDisguise() throws Exception {
        var json = """
                {
                  "type": "CARD",
                  "playerId": "%s",
                  "cardInstanceId": "%s",
                  "cardType": "DECOY",
                  "cardGrade": "I",
                  "targetEventId": "%s"
                }
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());

        var stored = objectMapper.readValue(json, StoredSubmittedAction.class);
        assertThatThrownBy(stored::toDomain)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("disguiseCategory");
    }

    @Test
    void nullifyTargetListSurvivesJsonRoundTripAndDomainRehydration() throws Exception {
        var targets = List.of(UUID.randomUUID(), UUID.randomUUID());
        var action = new SubmittedAction.CardAction(
                UUID.randomUUID(),
                UUID.randomUUID(),
                CardType.NULLIFY,
                CardGrade.II,
                null,
                null,
                null,
                null,
                null,
                targets,
                null);

        var stored = StoredSubmittedAction.fromDomain(action);
        var json = objectMapper.writeValueAsString(stored);
        var rehydrated =
                objectMapper.readValue(json, StoredSubmittedAction.class).toDomain();

        assertThat(rehydrated).isEqualTo(action);
        assertThat(json).contains("targetPlayerIds");
    }

    @Test
    void nullifyRequiresTargetList() throws Exception {
        var playerId = UUID.randomUUID();
        var cardId = UUID.randomUUID();
        var targetId = UUID.randomUUID();
        var json = """
                {
                  "type": "CARD",
                  "playerId": "%s",
                  "cardInstanceId": "%s",
                  "cardType": "NULLIFY",
                  "cardGrade": "I",
                  "targetPlayerId": "%s"
                }
                """.formatted(playerId, cardId, targetId);

        var stored = objectMapper.readValue(json, StoredSubmittedAction.class);
        assertThatThrownBy(stored::toDomain)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("targetPlayerIds");
    }
}
