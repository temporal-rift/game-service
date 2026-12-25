package io.github.temporalrift.game.action.infrastructure.adapter.in.rest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.MethodParameter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.mock.http.MockHttpInputMessage;

import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.infrastructure.adapter.in.rest.v1.model.SubmitRoundPlanRequest;

class RoundPlanRequestTest {
    private final DuplicateTargetListRequestBodyAdvice advice = new DuplicateTargetListRequestBodyAdvice();

    @Test
    void onlyPlanBodiesAreInspected() throws ReflectiveOperationException {
        var method = ActionController.class.getDeclaredMethod(
                "submitRoundPlan", UUID.class, Integer.class, Integer.class, SubmitRoundPlanRequest.class);
        assertThat(advice.supports(
                        new MethodParameter(method, 3), SubmitRoundPlanRequest.class, StringHttpMessageConverter.class))
                .isTrue();
        assertThat(advice.supports(new MethodParameter(method, 0), UUID.class, StringHttpMessageConverter.class))
                .isFalse();
    }

    @Test
    void preservesTheOriginalBodyAndHeadersForBinding() throws IOException {
        var plan = """
                {"planId":"%s","card":{"cardInstanceId":"%s","nullifyTargets":[
                    {"playerId":"%s","slot":"SPECIAL"},{"playerId":"%s","slot":"CARD"}]}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var bytes = plan.getBytes(StandardCharsets.UTF_8);
        var input = new MockHttpInputMessage(bytes);
        var verified =
                advice.beforeBodyRead(input, null, SubmitRoundPlanRequest.class, StringHttpMessageConverter.class);
        assertThat(verified.getHeaders()).isSameAs(input.getHeaders());
        assertThat(verified.getBody().readAllBytes()).isEqualTo(bytes);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "\"targetEventIds\":[\"%1$s\",\"%1$s\"]",
                "\"nullifyTargets\":[{\"playerId\":\"%1$s\",\"slot\":\"CARD\"},"
                        + "{\"playerId\":\"%1$s\",\"slot\":\"SPECIAL\"}]"
            })
    void duplicateTargetsFailBeforeBinding(String targets) {
        var body = """
                {"planId":"%s","card":{"cardInstanceId":"%s",%s}}
                """.formatted(UUID.randomUUID(), UUID.randomUUID(), targets.formatted(UUID.randomUUID()));
        assertThatThrownBy(() -> inspect(body)).isInstanceOf(InvalidActionTargetException.class);
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "{\"actionType\":\"PASS\"}",
                "{\"card\":{\"targetPlayerIds\":[]}}",
                "{} {}",
                "{\"card\":{},\"card\":{}}"
            })
    void malformedPlanHasAStableClientError(String body) {
        assertThatThrownBy(() -> inspect(body)).isInstanceOf(HttpMessageNotReadableException.class);
        var problem = new ActionExceptionHandler().handleInvalidActionDocument();
        assertThat(problem.getStatus()).isEqualTo(400);
        assertThat(problem.getProperties()).containsEntry("code", "400-01");
    }

    private void inspect(String body) throws IOException {
        advice.beforeBodyRead(
                new MockHttpInputMessage(body.getBytes(StandardCharsets.UTF_8)),
                null,
                SubmitRoundPlanRequest.class,
                StringHttpMessageConverter.class);
    }
}
