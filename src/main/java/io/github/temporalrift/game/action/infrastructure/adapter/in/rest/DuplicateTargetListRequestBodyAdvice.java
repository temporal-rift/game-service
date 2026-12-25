package io.github.temporalrift.game.action.infrastructure.adapter.in.rest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Type;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpInputMessage;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.servlet.mvc.method.annotation.RequestBodyAdvice;

import io.github.temporalrift.game.action.domain.actionround.InvalidActionTargetException;
import io.github.temporalrift.game.action.infrastructure.adapter.in.rest.v1.model.SubmitRoundPlanRequest;

/** Reject unknown plan fields and duplicate targets before permissive binding can change the player's intent. */
@ControllerAdvice(basePackageClasses = ActionController.class)
class DuplicateTargetListRequestBodyAdvice implements RequestBodyAdvice {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .enable(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    @Override
    public boolean supports(
            MethodParameter methodParameter, Type targetType, Class<? extends HttpMessageConverter<?>> converterType) {
        return SubmitRoundPlanRequest.class.isAssignableFrom(methodParameter.getParameterType());
    }

    @Override
    public HttpInputMessage beforeBodyRead(
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType)
            throws IOException {
        var body = inputMessage.getBody().readAllBytes();
        try {
            var request = OBJECT_MAPPER.readTree(body);
            if (request != null) {
                var card = request.path("card");
                rejectDuplicateTargetEventIds(card);
                rejectDuplicateTargetPlayerIds(card);
                OBJECT_MAPPER.treeToValue(request, SubmitRoundPlanRequest.class);
            }
        } catch (JsonProcessingException ex) {
            throw new HttpMessageNotReadableException("Invalid round plan", ex, inputMessage);
        }
        return new CachedHttpInputMessage(inputMessage, body);
    }

    @Override
    public Object afterBodyRead(
            Object body,
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return body;
    }

    @Override
    public Object handleEmptyBody(
            Object body,
            HttpInputMessage inputMessage,
            MethodParameter parameter,
            Type targetType,
            Class<? extends HttpMessageConverter<?>> converterType) {
        return body;
    }

    private static void rejectDuplicateTargetEventIds(JsonNode request) {
        var targetEventIds = request.path("targetEventIds");
        if (!targetEventIds.isArray()) {
            return;
        }

        var seen = new HashSet<UUID>();
        for (var targetEventId : targetEventIds) {
            if (!targetEventId.isTextual()) {
                continue;
            }
            try {
                if (!seen.add(UUID.fromString(targetEventId.textValue()))) {
                    throw InvalidActionTargetException.scanRequiresDistinctTargets();
                }
            } catch (IllegalArgumentException _) {
                // Generated UUID binding reports malformed target values through the normal request error contract.
            }
        }
    }

    private static void rejectDuplicateTargetPlayerIds(JsonNode request) {
        var targetPlayerIds = request.path("nullifyTargets");
        if (!targetPlayerIds.isArray()) {
            return;
        }

        var seen = new HashSet<UUID>();
        for (var target : targetPlayerIds) {
            var targetPlayerId = target.path("playerId");
            if (!targetPlayerId.isTextual()) {
                continue;
            }
            try {
                if (!seen.add(UUID.fromString(targetPlayerId.textValue()))) {
                    throw InvalidActionTargetException.nullifyRequiresDistinctTargets();
                }
            } catch (IllegalArgumentException _) {
                // Generated UUID binding reports malformed target values through the normal request error contract.
            }
        }
    }

    private record CachedHttpInputMessage(HttpInputMessage delegate, byte[] body) implements HttpInputMessage {

        @Override
        public InputStream getBody() {
            return new ByteArrayInputStream(body);
        }

        @Override
        public HttpHeaders getHeaders() {
            return delegate.getHeaders();
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof CachedHttpInputMessage(var otherDelegate, var otherBody)
                    && Objects.equals(delegate, otherDelegate)
                    && Arrays.equals(body, otherBody);
        }

        @Override
        public int hashCode() {
            return Objects.hash(delegate, Arrays.hashCode(body));
        }

        @Override
        public String toString() {
            return "CachedHttpInputMessage[delegate=" + delegate + ", body=" + Arrays.toString(body) + "]";
        }
    }
}
