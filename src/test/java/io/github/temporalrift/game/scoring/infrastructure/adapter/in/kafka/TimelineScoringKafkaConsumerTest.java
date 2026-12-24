package io.github.temporalrift.game.scoring.infrastructure.adapter.in.kafka;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.never;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.kafka.support.KafkaNull;
import org.springframework.messaging.Message;
import org.springframework.messaging.support.MessageBuilder;
import tools.jackson.databind.json.JsonMapper;

import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.AdjustedBandsPublishedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainBrokenPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ChainCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraResolutionCompletedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.EraTerminalResolution;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.OutcomeAppliedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ParadoxCascadedPayload;
import io.github.temporalrift.asyncapi.timelineevents.GeneratedChannelContract.ProbabilityStateRevealedPayload;
import io.github.temporalrift.game.scoring.application.command.EraScoringCompletionChecker;
import io.github.temporalrift.game.scoring.domain.event.AnnihilationResolved;
import io.github.temporalrift.game.scoring.domain.event.ChainLinkInvalidated;
import io.github.temporalrift.game.scoring.domain.event.EraResolutionCompleted;
import io.github.temporalrift.game.scoring.domain.event.MimicCopyResolved;
import io.github.temporalrift.game.scoring.domain.event.OutcomeApplied;
import io.github.temporalrift.game.scoring.domain.playerscore.ScoreReason;
import io.github.temporalrift.game.scoring.domain.port.out.EraScoringContextRepository;
import io.github.temporalrift.game.scoring.domain.port.out.TimelineOutcomeInboxRepository;
import io.github.temporalrift.game.shared.domain.model.ObjectiveMarkRules;
import io.github.temporalrift.game.shared.domain.port.out.GameEditionRepository;
import io.github.temporalrift.game.shared.domain.port.out.ProcessedEventRepository;

/**
 * Exercises the published {@code timeline.events} wire shape: envelope metadata in Kafka headers, the typed payload
 * as the record body (raw JSON bytes, the way the broker delivers it), and plain AsyncAPI message names as the
 * routing discriminator.
 */
@ExtendWith(MockitoExtension.class)
class TimelineScoringKafkaConsumerTest {

    static final UUID GAME_ID = UUID.randomUUID();
    static final int ERA_NUMBER = 1;
    static final String CONSUMER = "scoring.timeline-events";

    private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

    @Mock
    ProcessedEventRepository processedEventRepository;

    @Mock
    TimelineOutcomeInboxRepository outcomeInboxRepository;

    @Mock
    EraScoringContextRepository contextRepository;

    @Mock
    EraScoringCompletionChecker completionChecker;

    @Mock
    ApplicationEventPublisher applicationEventPublisher;

    @Mock
    GameEditionRepository editions;

    TimelineScoringKafkaConsumer consumer;

    @BeforeEach
    void setUp() {
        consumer = new TimelineScoringKafkaConsumer(
                processedEventRepository,
                outcomeInboxRepository,
                contextRepository,
                completionChecker,
                applicationEventPublisher,
                new TimelineScoringWireMapperImpl(),
                editions,
                JSON_MAPPER);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "ChainLinkAdded",
                "ChainCompleted",
                "ChainBroken",
                "ChainLinkInvalidated",
                "OutcomeApplied",
                "EraResolutionCompleted",
                "ParadoxCascaded",
                "CorruptInversionConfirmed",
                "MimicCopyResolved",
                "AnnihilationResolved"
            })
    void discardsMissingAndMismatchedGameAfterClaim(String type) {
        var chain = UUID.randomUUID();
        var actor = UUID.randomUUID();
        var target = UUID.randomUUID();
        Object payload = switch (type) {
            case "ChainLinkAdded" -> chainLinkAdded(chain, actor, 3);
            case "ChainCompleted" -> new ChainCompletedPayload(null, GAME_ID, 2, chain, actor, List.of());
            case "ChainBroken" -> new ChainBrokenPayload(null, GAME_ID, 3, chain, actor, target, 2);
            case "ChainLinkInvalidated" -> invalidated(chain, actor, "NO_WINNER");
            case "OutcomeApplied" -> outcomeApplied();
            case "EraResolutionCompleted" ->
                new EraResolutionCompletedPayload(
                        GAME_ID,
                        1,
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(),
                        List.of(new EraTerminalResolution(target, 0, "CASCADED", null)));
            case "ParadoxCascaded" -> paradoxCascaded(List.of());
            case "CorruptInversionConfirmed" ->
                new GeneratedChannelContract.CorruptInversionConfirmedPayload(
                        GAME_ID, ERA_NUMBER, 1, actor, target, chain, true);
            case "MimicCopyResolved" ->
                new GeneratedChannelContract.MimicCopyResolvedPayload(
                        GAME_ID, ERA_NUMBER, 2, actor, target, chain, true, false);
            case "AnnihilationResolved" ->
                new GeneratedChannelContract.AnnihilationResolvedPayload(
                        GAME_ID, ERA_NUMBER, 2, actor, target, chain, true, null, false, true);
            default -> throw new AssertionError(type);
        };
        for (var route : new String[] {null, UUID.randomUUID().toString()}) {
            var input = MessageBuilder.fromMessage(message(type, json(payload)))
                    .setHeader("gameId", route)
                    .build();
            givenClaim(input, true);
            consumer.handle(input);
            then(processedEventRepository).should().tryMarkProcessed(envelopeId(input), CONSUMER);
        }
        then(contextRepository).shouldHaveNoInteractions();
        then(outcomeInboxRepository).shouldHaveNoInteractions();
        then(completionChecker).shouldHaveNoInteractions();
        then(applicationEventPublisher).shouldHaveNoInteractions();
    }

    @Test
    void rejectsEmptyCascadeBeforeRecordingAFact() {
        var payload = new ParadoxCascadedPayload(GAME_ID, 2, List.of(), UUID.randomUUID(), List.of(), List.of());
        var message = message("ParadoxCascaded", json(payload));
        givenClaim(message, true);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> consumer.handle(message))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("paradoxIds");
        then(contextRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("unrelated event type — ignored without claiming")
    void handle_wrongEventType_ignored() {
        consumer.handle(message("ResolutionFailed", "{}"));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(outcomeInboxRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("renamed timeline band correction — ignored without claiming")
    void handle_adjustedBandsPublished_ignoredWithoutClaiming() {
        var payload = new AdjustedBandsPublishedPayload(GAME_ID, ERA_NUMBER, List.of());
        consumer.handle(message(GeneratedChannelContract.ADJUSTED_BANDS_PUBLISHED_EVENT_TYPE, json(payload)));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(outcomeInboxRepository).should(never()).save(any());
        then(contextRepository).should(never()).saveEraResolutionCompleted(any());
    }

    @Test
    @DisplayName("private per-player reveal — ignored without claiming, visibility unchanged")
    void handle_probabilityStateRevealed_ignoredWithoutClaiming() {
        var payload = new ProbabilityStateRevealedPayload(
                GAME_ID, ERA_NUMBER, 1, UUID.randomUUID(), UUID.randomUUID(), List.of());
        consumer.handle(message(GeneratedChannelContract.PROBABILITY_STATE_REVEALED_EVENT_TYPE, json(payload)));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(outcomeInboxRepository).should(never()).save(any());
        then(contextRepository).should(never()).saveEraResolutionCompleted(any());
    }

    @Test
    @DisplayName("namespaced event type from the retired envelope shape — ignored without claiming")
    void handle_namespacedEventType_ignored() {
        consumer.handle(message("timeline.ParadoxCascaded", json(paradoxCascaded(List.of()))));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(contextRepository).should(never()).recordParadoxCascadeFact(any(), anyInt(), any(), any(), any());
    }

    @Test
    @DisplayName("duplicate eventId — claimed as duplicate, no inbox write, no scoring")
    void handle_duplicateEventId_ignored() {
        var message = message("OutcomeApplied", json(outcomeApplied()));
        givenClaim(message, false);

        consumer.handle(message);

        then(outcomeInboxRepository).should(never()).save(any());
        then(completionChecker).should(never()).tryComplete(any(), anyInt());
    }

    @Test
    @DisplayName("unsupported envelope version — skipped without claiming so it can be reprocessed later")
    void handle_unsupportedVersion_skippedWithoutClaiming() {
        consumer.handle(message("OutcomeApplied", json(outcomeApplied()), 2));

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(outcomeInboxRepository).should(never()).save(any());
        then(completionChecker).should(never()).tryComplete(any(), anyInt());
    }

    @Test
    @DisplayName("missing eventId header — discarded without claiming")
    void handle_missingEventIdHeader_discarded() {
        var message = MessageBuilder.withPayload((Object) json(outcomeApplied()).getBytes(StandardCharsets.UTF_8))
                .setHeader("eventType", "OutcomeApplied")
                .setHeader("gameId", GAME_ID.toString())
                .setHeader("version", "1")
                .build();

        consumer.handle(message);

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(outcomeInboxRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("empty record body — discarded without claiming")
    void handle_emptyBody_discarded() {
        // A record published with a null value converts to KafkaNull, never to a null payload.
        var message = MessageBuilder.withPayload((Object) KafkaNull.INSTANCE)
                .setHeader("eventType", "OutcomeApplied")
                .setHeader("eventId", UUID.randomUUID().toString())
                .setHeader("gameId", GAME_ID.toString())
                .setHeader("version", "1")
                .build();

        consumer.handle(message);

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(outcomeInboxRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("OutcomeApplied — stored, then delegates the completion decision to the checker")
    void handle_outcomeApplied_savesAndDelegatesToCompletionChecker() {
        var payload = outcomeApplied();
        var message = message("OutcomeApplied", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        then(outcomeInboxRepository)
                .should()
                .save(new OutcomeApplied(
                        GAME_ID, ERA_NUMBER, payload.eventId(), payload.winningOutcomeId(), List.of(), List.of()));
        then(contextRepository).should().resolveRevisionistActions(GAME_ID, ERA_NUMBER);
        then(completionChecker).should().tryComplete(GAME_ID, ERA_NUMBER);
    }

    @Test
    @DisplayName("OutcomeApplied listing a consequential erasure — stored with that list")
    void handle_outcomeAppliedWithConsequentialErasure_storesTheList() {
        var erasedOutcomeId = UUID.randomUUID();
        var payload = new OutcomeAppliedPayload(
                GAME_ID, ERA_NUMBER, UUID.randomUUID(), UUID.randomUUID(), List.of(), List.of(erasedOutcomeId));
        var message = message("OutcomeApplied", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        then(outcomeInboxRepository)
                .should()
                .save(new OutcomeApplied(
                        GAME_ID,
                        ERA_NUMBER,
                        payload.eventId(),
                        payload.winningOutcomeId(),
                        List.of(),
                        List.of(erasedOutcomeId)));
    }

    @Test
    void rejectsOutcomeAppliedWithoutErasureEvidence() {
        var eventId = UUID.randomUUID();
        var winningOutcomeId = UUID.randomUUID();
        var body = """
                {"gameId":"%s","eraNumber":%d,"eventId":"%s","winningOutcomeId":"%s","finalProbabilities":[]}
                """.formatted(GAME_ID, ERA_NUMBER, eventId, winningOutcomeId);
        var message = message("OutcomeApplied", body);
        givenClaim(message, true);

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> consumer.handle(message))
                .isInstanceOf(tools.jackson.core.JacksonException.class)
                .hasMessageContaining("consequentialErasures");
        then(outcomeInboxRepository).shouldHaveNoInteractions();
    }

    @Test
    void objectiveEditionNeverStoresALegacyScoringBarrier() {
        var terminal = new EraTerminalResolution(UUID.randomUUID(), 0, "CASCADED", null);
        var payload = new EraResolutionCompletedPayload(
                GAME_ID, ERA_NUMBER, List.of(), List.of(), List.of(), List.of(), List.of(terminal));
        var message = message("EraResolutionCompleted", json(payload));
        givenClaim(message, true);
        given(editions.find(GAME_ID)).willReturn(Optional.of(ObjectiveMarkRules.FIVE_ERAS));

        consumer.handle(message);

        then(contextRepository).shouldHaveNoInteractions();
        then(completionChecker).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("EraResolutionCompleted — persists the barrier before resolving declarations and checking completion")
    void handle_eraResolutionCompleted_persistsBarrierThenResolvesDeclarations() {
        var cascadedEventId = UUID.randomUUID();
        var payload = new EraResolutionCompletedPayload(
                GAME_ID,
                ERA_NUMBER,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new EraTerminalResolution(cascadedEventId, 0, "CASCADED", null)));
        var message = message("EraResolutionCompleted", json(payload));
        givenClaim(message, true);
        given(contextRepository.resolveActivistDeclarations(GAME_ID, ERA_NUMBER))
                .willReturn(List.of());

        consumer.handle(message);

        then(contextRepository)
                .should()
                .saveEraResolutionCompleted(new EraResolutionCompleted(
                        GAME_ID,
                        ERA_NUMBER,
                        List.of(new EraResolutionCompleted.TerminalResolution(
                                cascadedEventId, 0, EraResolutionCompleted.TerminalState.CASCADED, null))));
        then(contextRepository).should().resolveRevisionistActions(GAME_ID, ERA_NUMBER);
        then(contextRepository).should().resolveActivistDeclarations(GAME_ID, ERA_NUMBER);
        then(completionChecker).should().tryComplete(GAME_ID, ERA_NUMBER);
    }

    @Test
    @DisplayName("ChainLinkThreaded — ignored without claiming, since a Weaver link never affects scoring")
    void handle_chainLinkThreaded_ignored() {
        var message = message(
                "ChainLinkThreaded",
                json(Map.of(
                        "gameId",
                        GAME_ID,
                        "eraNumber",
                        2,
                        "chainId",
                        UUID.randomUUID(),
                        "playerId",
                        UUID.randomUUID(),
                        "eventId",
                        UUID.randomUUID(),
                        "outcomeId",
                        UUID.randomUUID())));

        consumer.handle(message);

        then(processedEventRepository).shouldHaveNoInteractions();
        then(contextRepository).shouldHaveNoInteractions();
    }

    @Test
    @DisplayName("ChainLinkAdded — records a link fact for the Weaver, stamped with the confirmed link's era")
    void handle_chainLinkAdded_recordsLinkFact() {
        var playerId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var message = message("ChainLinkAdded", json(chainLinkAdded(chainId, playerId, 3)));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordChainFact(envelopeId(message), GAME_ID, playerId, chainId, ScoreReason.CHAIN_LINK_ADDED, 3);
    }

    @Test
    @DisplayName("duplicate ChainLinkAdded eventId — claimed as duplicate, no fact recorded")
    void handle_duplicateChainLinkAddedEventId_ignored() {
        var message = message("ChainLinkAdded", json(chainLinkAdded(UUID.randomUUID(), UUID.randomUUID(), 2)));
        givenClaim(message, false);

        consumer.handle(message);

        then(contextRepository).should(never()).recordChainFact(any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("ChainReAnchored — not a scoring fact, never claimed or recorded")
    void handle_chainReAnchored_recordsNothing() {
        var message = message("ChainReAnchored", "{}");

        consumer.handle(message);

        then(processedEventRepository).should(never()).tryMarkProcessed(any(), any());
        then(contextRepository).should(never()).recordChainFact(any(), any(), any(), any(), any(), anyInt());
    }

    @Test
    @DisplayName("ChainCompleted — records a chain fact for the completing player, stamped with the event's own era")
    void handle_chainCompleted_recordsChainFact() {
        var playerId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var message = message(
                "ChainCompleted", json(new ChainCompletedPayload(null, GAME_ID, 2, chainId, playerId, List.of())));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordChainFact(envelopeId(message), GAME_ID, playerId, chainId, ScoreReason.CHAIN_COMPLETED, 2);
    }

    @Test
    @DisplayName(
            "ChainBroken — records a chain fact for the Weaver whose chain broke, stamped with the event's own era")
    void handle_chainBroken_recordsChainFactForChainOwner() {
        var playerId = UUID.randomUUID();
        var paradoxId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var message =
                message("ChainBroken", json(new ChainBrokenPayload(null, GAME_ID, 3, chainId, playerId, paradoxId, 2)));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordChainFact(envelopeId(message), GAME_ID, playerId, chainId, ScoreReason.CHAIN_BROKEN, 3);
    }

    @Test
    @DisplayName("ChainLinkInvalidated — a link whose event resolved differently records a miss for its Weaver")
    void handle_chainLinkInvalidated_resolvedDifferently_recordsMiss() {
        var playerId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var message = message("ChainLinkInvalidated", json(invalidated(chainId, playerId, "RESOLVED_DIFFERENTLY")));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordChainFact(envelopeId(message), GAME_ID, playerId, chainId, ScoreReason.CHAIN_LINK_MISSED, 3);
        then(completionChecker).should().tryComplete(GAME_ID, 3);
    }

    @ParameterizedTest
    @ValueSource(strings = {"NO_WINNER", "CHAIN_CONFLICT_CLEARED", "ANNIHILATE_ABSORBED", "GAME_ENDED"})
    @DisplayName("ChainLinkInvalidated — a clear that is not a miss records only the cleared link")
    void handle_chainLinkInvalidated_otherCauses_recordClearedLinkOnly(String cause) {
        var playerId = UUID.randomUUID();
        var chainId = UUID.randomUUID();
        var message = message("ChainLinkInvalidated", json(invalidated(chainId, playerId, cause)));
        givenClaim(message, true);

        consumer.handle(message);

        var recorded = ArgumentCaptor.forClass(ChainLinkInvalidated.class);
        then(contextRepository)
                .should()
                .recordClearedLink(ArgumentMatchers.eq(envelopeId(message)), recorded.capture());

        then(completionChecker).should().tryComplete(GAME_ID, 3);
        then(contextRepository).shouldHaveNoMoreInteractions();
        assertThat(recorded.getValue().chainId()).isEqualTo(chainId);
        assertThat(recorded.getValue().playerId()).isEqualTo(playerId);
        assertThat(recorded.getValue().isMiss()).isFalse();
    }

    @Test
    @DisplayName("MimicCopyResolved — records the copy fact as given")
    void handle_mimicCopyResolved_recordsTheCopy() {
        var playerId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var payload = new GeneratedChannelContract.MimicCopyResolvedPayload(
                GAME_ID, ERA_NUMBER, 2, playerId, targetEventId, targetOutcomeId, true, false);
        var message = message("MimicCopyResolved", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordMimicCopy(new MimicCopyResolved(
                        GAME_ID, ERA_NUMBER, 2, playerId, targetEventId, targetOutcomeId, true, false));
    }

    @Test
    @DisplayName("AnnihilationResolved — an Annihilate blocked by chain protection is recorded as not erased")
    void handle_annihilationResolved_blockedByChainProtection_recordsNotErased() {
        var playerId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var payload = new GeneratedChannelContract.AnnihilationResolvedPayload(
                GAME_ID, ERA_NUMBER, 2, playerId, targetEventId, targetOutcomeId, true, null, false, true);
        var message = message("AnnihilationResolved", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        var recorded = ArgumentCaptor.forClass(AnnihilationResolved.class);
        then(contextRepository).should().recordAnnihilation(recorded.capture());
        assertThat(recorded.getValue().erased()).isFalse();
        assertThat(recorded.getValue().blockedByChainProtection()).isTrue();
    }

    private static Map<String, Object> invalidated(UUID chainId, UUID playerId, String cause) {
        return Map.of(
                "gameId",
                GAME_ID,
                "eraNumber",
                3,
                "chainId",
                chainId,
                "playerId",
                playerId,
                "invalidatedEventId",
                UUID.randomUUID(),
                "invalidatedOutcomeId",
                UUID.randomUUID(),
                "chainLength",
                1,
                "cause",
                cause);
    }

    @Test
    @DisplayName("ParadoxCascaded — records a paradox cascade fact stamped with the event's own era")
    void handle_paradoxCascaded_recordsParadoxCascadeFact() {
        var detonatedByPlayerIds = List.of(UUID.randomUUID());
        var firstId = UUID.randomUUID();
        var payload = new ParadoxCascadedPayload(
                GAME_ID, 2, List.of(firstId, UUID.randomUUID()), UUID.randomUUID(), List.of(), detonatedByPlayerIds);
        var message = message("ParadoxCascaded", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordParadoxCascadeFact(GAME_ID, 2, firstId, payload.affectedEventId(), detonatedByPlayerIds);
        then(completionChecker).should().tryComplete(GAME_ID, 2);
        then(contextRepository).shouldHaveNoMoreInteractions();
    }

    @Test
    @DisplayName("ParadoxCascaded without the optional detonatedByPlayerIds — recorded as an empty list")
    void handle_paradoxCascadedWithoutDetonators_recordsEmptyList() {
        var paradoxId = UUID.randomUUID();
        var affectedEventId = UUID.randomUUID();
        var body = """
                {"gameId":"%s","eraNumber":2,"paradoxIds":["%s"],
                 "affectedEventId":"%s","carryForwardProbabilityState":[]}
                """.formatted(GAME_ID, paradoxId, affectedEventId);
        var message = message("ParadoxCascaded", body);
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository).should().recordParadoxCascadeFact(GAME_ID, 2, paradoxId, affectedEventId, List.of());
    }

    @Test
    @DisplayName("duplicate ParadoxCascaded eventId — claimed as duplicate, no fact recorded")
    void handle_duplicateParadoxCascadedEventId_ignored() {
        var message = message("ParadoxCascaded", json(paradoxCascaded(List.of())));
        givenClaim(message, false);

        consumer.handle(message);

        then(contextRepository).should(never()).recordParadoxCascadeFact(any(), anyInt(), any(), any(), any());
    }

    @Test
    @DisplayName("CorruptInversionConfirmed — confirms the correlation by target coordinates")
    void handle_corruptInversionConfirmed_confirmsByTarget() {
        var corruptingPlayerId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var payload = new GeneratedChannelContract.CorruptInversionConfirmedPayload(
                GAME_ID, ERA_NUMBER, 1, corruptingPlayerId, targetEventId, targetOutcomeId, true);
        var message = message("CorruptInversionConfirmed", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .confirmCorruptInversionForTarget(GAME_ID, ERA_NUMBER, corruptingPlayerId, targetEventId, true);
    }

    @Test
    @DisplayName("duplicate CorruptInversionConfirmed eventId — claimed as duplicate, no confirmation recorded")
    void handle_duplicateCorruptInversionConfirmed_ignored() {
        var payload = new GeneratedChannelContract.CorruptInversionConfirmedPayload(
                GAME_ID, ERA_NUMBER, 1, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), false);
        var message = message("CorruptInversionConfirmed", json(payload));
        givenClaim(message, false);

        consumer.handle(message);

        then(contextRepository)
                .should(never())
                .confirmCorruptInversionForTarget(any(), anyInt(), any(), any(), ArgumentMatchers.anyBoolean());
    }

    @Test
    @DisplayName("AnnihilationResolved — records the confirmed Annihilate with both flags")
    void handle_annihilationResolved_recordsAnnihilation() {
        var playerId = UUID.randomUUID();
        var targetEventId = UUID.randomUUID();
        var targetOutcomeId = UUID.randomUUID();
        var payload = new GeneratedChannelContract.AnnihilationResolvedPayload(
                GAME_ID, ERA_NUMBER, 2, playerId, targetEventId, targetOutcomeId, true, null, false, null);
        var message = message("AnnihilationResolved", json(payload));
        givenClaim(message, true);

        consumer.handle(message);

        then(contextRepository)
                .should()
                .recordAnnihilation(new AnnihilationResolved(
                        GAME_ID, ERA_NUMBER, 2, playerId, targetEventId, targetOutcomeId, true, false));
    }

    @Test
    @DisplayName("duplicate AnnihilationResolved eventId — claimed as duplicate, nothing recorded")
    void handle_duplicateAnnihilationResolved_ignored() {
        var payload = new GeneratedChannelContract.AnnihilationResolvedPayload(
                GAME_ID,
                ERA_NUMBER,
                1,
                UUID.randomUUID(),
                UUID.randomUUID(),
                UUID.randomUUID(),
                true,
                null,
                true,
                null);
        var message = message("AnnihilationResolved", json(payload));
        givenClaim(message, false);

        consumer.handle(message);

        then(contextRepository).should(never()).recordAnnihilation(any());
    }

    private static UUID envelopeId(Message<Object> message) {
        return UUID.fromString((String) message.getHeaders().get("eventId"));
    }

    private void givenClaim(Message<Object> message, boolean claimed) {
        var eventId = envelopeId(message);
        given(processedEventRepository.tryMarkProcessed(eventId, CONSUMER)).willReturn(claimed);
    }

    private static OutcomeAppliedPayload outcomeApplied() {
        return new OutcomeAppliedPayload(
                GAME_ID, ERA_NUMBER, UUID.randomUUID(), UUID.randomUUID(), List.of(), List.of());
    }

    private static ParadoxCascadedPayload paradoxCascaded(List<UUID> detonatedByPlayerIds) {
        var paradoxId = UUID.randomUUID();
        return new ParadoxCascadedPayload(
                GAME_ID, 2, List.of(paradoxId), UUID.randomUUID(), List.of(), detonatedByPlayerIds);
    }

    private static Map<String, Object> chainLinkAdded(UUID chainId, UUID playerId, int eraNumber) {
        return Map.of(
                "gameId", GAME_ID,
                "chainId", chainId,
                "playerId", playerId,
                "linkedEventId", UUID.randomUUID(),
                "linkedOutcomeId", UUID.randomUUID(),
                "chainLength", 1,
                "eraNumber", eraNumber);
    }

    private static String json(Object payload) {
        return JSON_MAPPER.writeValueAsString(payload);
    }

    private static Message<Object> message(String eventType, String body) {
        return message(eventType, body, 1);
    }

    private static Message<Object> message(String eventType, String body, int version) {
        return MessageBuilder.withPayload((Object) body.getBytes(StandardCharsets.UTF_8))
                .setHeader("eventType", eventType)
                .setHeader("eventId", UUID.randomUUID().toString())
                .setHeader("aggregateId", UUID.randomUUID().toString())
                .setHeader("aggregateType", "FutureEvent")
                .setHeader("gameId", GAME_ID.toString())
                .setHeader("occurredAt", Instant.parse("2026-08-09T12:00:00Z").toString())
                .setHeader("version", String.valueOf(version))
                .build();
    }
}
