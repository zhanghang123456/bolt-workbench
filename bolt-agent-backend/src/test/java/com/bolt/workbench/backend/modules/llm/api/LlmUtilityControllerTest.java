package com.bolt.workbench.backend.modules.llm.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.parser.BoltContractMessageParser;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmCallRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmProviderDto;
import com.bolt.workbench.backend.modules.llm.api.mapper.LlmApiMapper;
import com.bolt.workbench.backend.modules.llm.api.mapper.LlmExceptionMapper;
import com.bolt.workbench.backend.modules.llm.application.EnhancePromptApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhancementCommand;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.llm.infrastructure.stream.PlainTextTokenStreamWriter;
import com.bolt.workbench.backend.modules.llm.infrastructure.stream.RawTokenFluxAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

class LlmUtilityControllerTest {

    /**
     * 验证默认 `/api/llmcall` 仍走 JSON 分支，不受 enhancer 流式改造影响。
     */
    @Test
    void shouldUseJsonBranchWhenStreamOutputMissing() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        RequestContext requestContext = new RequestContext("trace-1", "request-1", null, null, null, Map.of(), Map.of());
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(service.execute(any())).thenReturn(LlmExecutionResult.builder()
                .text("<selection><templateName>react-basic-starter</templateName></selection>")
                .finishReason("STOP")
                .usage(new LlmUsage(1, 2, 3))
                .providerMetadata(Map.of("id", "resp-1"))
                .build());

        WebTestClient client = client(service, enhanceService, extractor);

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "starter template selection prompt",
                          "message": "create a todo app",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertNotNull(body);
        assertTrue(body.startsWith("{\"text\":"));
        assertTrue(body.contains("\"finishReason\":\"STOP\""));
        assertTrue(body.contains("\"usage\":{\"inputTokens\":1,\"outputTokens\":2,\"totalTokens\":3}"));
        assertTrue(body.contains("\"providerMetadata\":{\"id\":\"resp-1\"}"));
        assertFalse(body.contains("\"data\":"));
        assertFalse(body.contains("data:"));

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        Mockito.verify(service).execute(commandCaptor.capture());
        assertSame(requestContext, commandCaptor.getValue().getRequestContext());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
        assertFalse(Boolean.TRUE.equals(commandCaptor.getValue().getOptions().getStreamOutput()));
        Mockito.verify(service, Mockito.never()).stream(any());
        Mockito.verifyNoInteractions(enhanceService);
    }

    @Test
    void shouldUseJsonBranchWhenStreamOutputFalse() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        RequestContext requestContext = new RequestContext("trace-false", "request-false", null, null, null, Map.of(), Map.of());
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(service.execute(any())).thenReturn(LlmExecutionResult.builder()
                .text("plain json response")
                .finishReason("STOP")
                .usage(new LlmUsage(1, 1, 2))
                .providerMetadata(Map.of())
                .build());

        WebTestClient client = client(service, enhanceService, extractor);

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "You are helpful",
                          "message": "Say hello",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" },
                          "streamOutput": false
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertNotNull(body);
        assertTrue(body.startsWith("{\"text\":"));
        Mockito.verify(service).execute(any());
        Mockito.verify(service, Mockito.never()).stream(any());
        Mockito.verifyNoInteractions(enhanceService);
    }

    /**
     * 验证 streamOutput=true 走 raw text stream，不写 SSE 前缀或 JSON 包装。
     */
    @Test
    void shouldReturnRawTextWhenLlmCallStreamOutputEnabled() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        RequestContext requestContext = new RequestContext("trace-stream", "request-stream", null, null, null, Map.of(), Map.of());
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(service.stream(any())).thenReturn(Flux.just("hel", "lo"));

        WebTestClient client = client(service, enhanceService, extractor);

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "You are helpful",
                          "message": "Say hello",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" },
                          "streamOutput": true
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/plain;charset=UTF-8")
                .expectHeader().valueEquals("Cache-Control", "no-cache")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("hello", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\"text\":"));

        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        Mockito.verify(service).stream(commandCaptor.capture());
        assertSame(requestContext, commandCaptor.getValue().getRequestContext());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
        assertTrue(Boolean.TRUE.equals(commandCaptor.getValue().getOptions().getStreamOutput()));
        Mockito.verify(service, Mockito.never()).execute(any());
        Mockito.verifyNoInteractions(enhanceService);
    }

    /**
     * 验证 enhancer 返回 legacy 头与 raw text body，不出现 SSE / JSON 包装。
     */
    @Test
    void shouldReturnRawTextEnhancerStream() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        RequestContext requestContext = new RequestContext("trace-10", "request-10", null, null, null, Map.of(), Map.of());
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(enhanceService.enhance(any())).thenReturn(Flux.just("hel", "lo"));

        WebTestClient client = client(service, enhanceService, extractor);

        String body = client.post()
                .uri("/api/enhancer")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "build a todo app",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectHeader().valueEquals("Cache-Control", "no-cache")
                .expectHeader().valueEquals("Connection", "keep-alive")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("hello", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\"text\":"));

        ArgumentCaptor<PromptEnhancementCommand> commandCaptor = ArgumentCaptor.forClass(PromptEnhancementCommand.class);
        Mockito.verify(enhanceService).enhance(commandCaptor.capture());
        assertSame(requestContext, commandCaptor.getValue().getRequestContext());
        assertEquals("build a todo app", commandCaptor.getValue().getOriginalPrompt());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
    }

    /**
     * 验证流开始前的参数错误返回 400 纯文本，避免全局异常处理改写成 JSON。
     */
    @Test
    void shouldAllowEnhancerModelMissingForRuntimeProfileDefault() {
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        Mockito.when(enhanceService.enhance(any())).thenReturn(Flux.just("enhanced"));
        WebTestClient client = client(
                Mockito.mock(LlmCallApplicationService.class),
                enhanceService,
                passthroughExtractor());

        String body = client.post()
                .uri("/api/enhancer")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "build a todo app",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("enhanced", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("{\"error\":"));

        ArgumentCaptor<PromptEnhancementCommand> commandCaptor = ArgumentCaptor.forClass(PromptEnhancementCommand.class);
        Mockito.verify(enhanceService).enhance(commandCaptor.capture());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
        assertEquals(null, commandCaptor.getValue().getModelSelection().getModel());
    }

    /**
     * 验证凭证缺失映射为 401 文本错误，保持 legacy enhancer 契约。
     */
    @Test
    void shouldReturnUnauthorizedWhenEnhancerCredentialMissing() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        Mockito.when(enhanceService.enhance(any()))
                .thenThrow(new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key"));

        WebTestClient client = client(service, enhanceService, passthroughExtractor());

        String body = client.post()
                .uri("/api/enhancer")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "build a todo app",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_PLAIN)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("Invalid or missing API key", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("{\"error\":"));
    }

    /**
     * 验证流开始前的 5xx enhancer 错误也返回可读文本，避免前端只能看到空 body。
     */
    @Test
    void shouldReturnPlainTextWhenEnhancerPreflightFailsWithInternalError() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        Mockito.when(enhanceService.enhance(any()))
                .thenThrow(new IllegalStateException("provider returned no stream"));

        WebTestClient client = client(service, enhanceService, passthroughExtractor());

        String body = client.post()
                .uri("/api/enhancer")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "build a todo app",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().is5xxServerError()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_PLAIN)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("provider returned no stream", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("{\"error\":"));
    }

    /**
     * 验证流开始后的异常只截断输出，不会把错误包装写入 body。
     */
    @Test
    void shouldStopEnhancerStreamWithoutWritingErrorWrapper() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        EnhancePromptApplicationService enhanceService = Mockito.mock(EnhancePromptApplicationService.class);
        Mockito.when(enhanceService.enhance(any()))
                .thenReturn(Flux.concat(Flux.just("hel", "lo"), Flux.error(new IllegalStateException("boom"))));

        WebTestClient client = client(service, enhanceService, passthroughExtractor());

        String body = client.post()
                .uri("/api/enhancer")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "build a todo app",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("hello", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\"error\":"));
    }

    @Test
    void shouldAllowLlmCallModelMissingForRuntimeProfileDefault() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(service.execute(any())).thenReturn(LlmExecutionResult.builder()
                .text("default model response")
                .finishReason("STOP")
                .usage(new LlmUsage(1, 1, 2))
                .providerMetadata(Map.of())
                .build());
        WebTestClient client = client(
                service,
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new LlmCallRequestDto("system", "create a todo app", null, new LlmProviderDto("OpenAI", null, null), null, null, null, null, null, null))
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertNotNull(body);
        assertTrue(body.contains("default model response"));
        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        Mockito.verify(service).execute(commandCaptor.capture());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
        assertEquals(null, commandCaptor.getValue().getModelSelection().getModel());
    }

    @Test
    void shouldReturnBadRequestWhenProviderMissing() {
        WebTestClient client = client(
                Mockito.mock(LlmCallApplicationService.class),
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(new LlmCallRequestDto("system", "create a todo app", "gpt-4o", null, null, null, null, null, null, null))
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.error").isEqualTo(true)
                .jsonPath("$.message").isEqualTo("Invalid or missing provider")
                .jsonPath("$.statusCode").isEqualTo(400)
                .jsonPath("$.isRetryable").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("unknown");
    }

    @Test
    void shouldAllowLlmCallStreamModelMissingForRuntimeProfileDefault() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(service.stream(any())).thenReturn(Flux.just("token"));
        WebTestClient client = client(
                service,
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "starter template selection prompt",
                          "message": "create a todo app",
                          "provider": { "name": "OpenAI" },
                          "streamOutput": true
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/plain;charset=UTF-8")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertNotNull(body);
        assertEquals("token", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\"error\":"));
        ArgumentCaptor<LlmExecutionCommand> commandCaptor = ArgumentCaptor.forClass(LlmExecutionCommand.class);
        Mockito.verify(service).stream(commandCaptor.capture());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
        assertEquals(null, commandCaptor.getValue().getModelSelection().getModel());
    }

    @Test
    void shouldReturnLegacyJsonWhenLlmCallCredentialMissing() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(service.execute(any()))
                .thenThrow(new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key"));

        WebTestClient client = client(
                service,
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "You are helpful",
                          "message": "Say hello",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.error").isEqualTo(true)
                .jsonPath("$.message").isEqualTo("Invalid or missing API key")
                .jsonPath("$.statusCode").isEqualTo(401)
                .jsonPath("$.isRetryable").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("OpenAI")
                .jsonPath("$.metadata.traceId").isEqualTo("trace-2")
                .jsonPath("$.metadata.requestId").isEqualTo("request-2");
    }

    @Test
    void shouldReturnLegacyJsonTokenLimitErrorWhenLlmCallRejected() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(service.execute(any()))
                .thenThrow(new BizException(
                        ErrorCodes.INVALID_REQUEST,
                        "Requested tokens (200000) exceed model's completion limit (16384). Consider using a model with higher token limits."));

        WebTestClient client = client(
                service,
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "You are helpful",
                          "message": "Say hello",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.error").isEqualTo(true)
                .jsonPath("$.message").value(value -> assertTrue(((String) value).startsWith("Token limit error: ")))
                .jsonPath("$.statusCode").isEqualTo(400)
                .jsonPath("$.isRetryable").isEqualTo(false)
                .jsonPath("$.provider").isEqualTo("OpenAI");
    }

    @Test
    void shouldReturnUnauthorizedWhenLlmCallStreamCredentialMissing() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(service.stream(any()))
                .thenThrow(new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key"));

        WebTestClient client = client(
                service,
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "You are helpful",
                          "message": "Say hello",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" },
                          "streamOutput": true
                        }
                        """)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().contentType("text/plain;charset=UTF-8")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("Invalid or missing API key", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\"error\":"));
        Mockito.verify(service).stream(any());
        Mockito.verify(service, Mockito.never()).execute(any());
    }

    @Test
    void shouldStopLlmCallStreamWithoutWritingErrorWrapper() {
        LlmCallApplicationService service = Mockito.mock(LlmCallApplicationService.class);
        Mockito.when(service.stream(any()))
                .thenReturn(Flux.concat(Flux.just("hel", "lo"), Flux.error(new IllegalStateException("boom"))));

        WebTestClient client = client(
                service,
                Mockito.mock(EnhancePromptApplicationService.class),
                passthroughExtractor());

        String body = client.post()
                .uri("/api/llmcall")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "system": "You are helpful",
                          "message": "Say hello",
                          "model": "gpt-4o",
                          "provider": { "name": "OpenAI" },
                          "streamOutput": true
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/plain;charset=UTF-8")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("hello", body);
        assertFalse(body.contains("data:"));
        assertFalse(body.contains("event:"));
        assertFalse(body.contains("{\"error\":"));
    }

    private WebTestClient client(
            LlmCallApplicationService service,
            EnhancePromptApplicationService enhanceService,
            RequestContextExtractor extractor) {
        LlmApiMapper llmApiMapper = new LlmApiMapper(new BoltContractMessageParser());
        return WebTestClient.bindToController(new LlmUtilityController(
                        service,
                        enhanceService,
                        new PlainTextTokenStreamWriter(new RawTokenFluxAdapter()),
                        extractor,
                        llmApiMapper,
                        new LlmExceptionMapper(llmApiMapper),
                        new ObjectMapper()))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private RequestContextExtractor passthroughExtractor() {
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-2", "request-2", null, null, null, Map.of(), Map.of()));
        return extractor;
    }
}
