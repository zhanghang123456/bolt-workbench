package com.bolt.workbench.backend.modules.llm.api.mapper;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.parser.BoltContractMessageParser;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LlmExceptionMapperTest {

    private final LlmExceptionMapper mapper = new LlmExceptionMapper(new LlmApiMapper(new BoltContractMessageParser()));

    /**
     * 凭证类异常需要压成 legacy 401，并保留调用侧传入的 provider 名称。
     */
    @Test
    void shouldMapCredentialErrorToUnauthorizedLegacyBody() {
        LlmExceptionMapper.LegacyErrorMapping mapping = mapper.toLegacyError(
                new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key"),
                new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of()),
                "OpenAI");

        assertEquals(HttpStatus.UNAUTHORIZED, mapping.getStatus());
        assertEquals("Invalid or missing API key", mapping.getMessage());
        assertTrue(mapping.getBody().isError());
        assertEquals(401, mapping.getBody().getStatusCode());
        assertFalse(mapping.getBody().isRetryable());
        assertEquals("OpenAI", mapping.getBody().getProvider());
        assertEquals("trace-1", mapping.getBody().getMetadata().getTraceId());
    }

    /**
     * token limit 异常需要统一改写前缀，前端才能继续复用 legacy 提示逻辑。
     */
    @Test
    void shouldMapTokenLimitErrorToBadRequest() {
        LlmExceptionMapper.LegacyErrorMapping mapping = mapper.toLegacyError(
                new BizException(
                        ErrorCodes.INVALID_REQUEST,
                        "Requested tokens (200000) exceed model's completion limit (16384). Consider using a model with higher token limits.",
                        Map.of("provider", "OpenAI")),
                null,
                null);

        assertEquals(HttpStatus.BAD_REQUEST, mapping.getStatus());
        assertTrue(mapping.getMessage().startsWith("Token limit error: "));
        assertEquals(400, mapping.getBody().getStatusCode());
        assertFalse(mapping.getBody().isRetryable());
        assertEquals("OpenAI", mapping.getBody().getProvider());
    }

    @Test
    void shouldMapUnknownErrorToRetryableInternalError() {
        LlmExceptionMapper.LegacyErrorMapping mapping = mapper.toLegacyError(
                new IllegalStateException("boom"),
                null,
                null);

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, mapping.getStatus());
        assertEquals("An unexpected error occurred", mapping.getMessage());
        assertTrue(mapping.getBody().isRetryable());
        assertEquals("unknown", mapping.getBody().getProvider());
    }
}
