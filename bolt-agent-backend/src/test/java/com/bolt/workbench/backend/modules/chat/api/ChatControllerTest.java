package com.bolt.workbench.backend.modules.chat.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.contract.dto.stream.DoneEventDto;
import com.bolt.workbench.backend.contract.serializer.BoltContractStreamSerializer;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.infrastructure.web.SseResponseWriter;
import com.bolt.workbench.backend.infrastructure.web.TypedSseResponseWriter;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.chat.api.dto.observation.ChatObservationRequestDto;
import com.bolt.workbench.backend.modules.chat.api.mapper.observation.ChatObservationApiMapper;
import com.bolt.workbench.backend.modules.chat.api.mapper.ChatApiMapper;
import com.bolt.workbench.backend.modules.chat.application.ChatApplicationService;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.react.observation.AgentObservationSubmitCommand;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepStatus;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

class ChatControllerTest {

    /**
     * 验证 legacy writer 已从默认主路径隔离到显式 `/api/chat/legacy`。
     */
    @Test
    void shouldWriteLegacyStreamForExplicitLegacyRequest() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);
        RequestContext requestContext = new RequestContext("trace-chat", "request-chat", null, null, null, Map.of(), Map.of());
        ChatExecutionCommand command = ChatExecutionCommand.builder().requestContext(requestContext).build();

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(mapper.toExecutionCommand(any(), any())).thenReturn(command);
        Mockito.when(service.stream(command)).thenReturn(Flux.just(new DoneEventDto("trace-chat", Instant.EPOCH, "stop")));

        WebTestClient client = client(service, featureFlagService, extractor, mapper);

        String body = client.post()
                .uri("/api/chat/legacy")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "messages": [],
                          "model": "gpt-5-mini",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectHeader().valueEquals("Connection", "keep-alive")
                .expectHeader().valueEquals("Cache-Control", "no-cache")
                .expectHeader().valueEquals("Text-Encoding", "chunked")
                .expectHeader().valueEquals("x-vercel-ai-data-stream", "v1")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertTrue(body.startsWith("d:{"));
        assertTrue(body.contains("\"finishReason\":\"stop\""));
        assertTrue(body.contains("\"usage\":{"));
        assertTrue(body.contains("\"promptTokens\":0"));
        assertTrue(body.contains("\"completionTokens\":0"));
        assertTrue(body.contains("\"totalTokens\":0"));

        ArgumentCaptor<ChatRequestDto> requestCaptor = ArgumentCaptor.forClass(ChatRequestDto.class);
        Mockito.verify(mapper).toExecutionCommand(requestCaptor.capture(), any());
        assertSame(requestContext, command.getRequestContext());
        assertTrue(requestCaptor.getValue().getMessages().isEmpty());
        assertEquals(null, requestCaptor.getValue().getConversationId());
        Mockito.verify(service).stream(command);
    }

    /**
     * T08：默认 `/api/chat` 主路径应使用 typed SSE v2 writer，不再输出 legacy data stream。
     */
    @Test
    void shouldWriteTypedV2StreamForDefaultChatRequest() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);
        RequestContext requestContext = new RequestContext("trace-chat-v2", "request-chat-v2", null, null, null, Map.of(), Map.of());
        ChatExecutionCommand command = ChatExecutionCommand.builder().requestContext(requestContext).build();

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(mapper.toExecutionCommand(any(), any())).thenReturn(command);
        Mockito.when(service.streamV2(command)).thenReturn(Flux.just(ChatStreamEvent.of(
                ChatStreamEventType.RUN_STARTED,
                Map.of("runId", "run-v2"))));

        WebTestClient client = client(service, featureFlagService, extractor, mapper);

        String body = client.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "messages": [],
                          "model": "gpt-5-mini",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectHeader().valueEquals("X-Bolt-Chat-Stream", "v2")
                .expectHeader().doesNotExist("x-vercel-ai-data-stream")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertTrue(body.contains("event: run.started"));
        assertTrue(body.contains("\"protocolVersion\":2"));
        assertTrue(body.contains("\"runId\":\"run-v2\""));
        Mockito.verify(service).streamV2(command);
        Mockito.verify(service, Mockito.never()).stream(command);
    }

    /**
     * T09：新协议追加消息可以通过请求体传 conversationId，Controller 不要求旧前端改成必填。
     */
    @Test
    void shouldPassOptionalBodyConversationIdToMapper() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);
        RequestContext requestContext = new RequestContext("trace-chat", "request-chat", null, null, null, Map.of(), Map.of());
        ChatExecutionCommand command = ChatExecutionCommand.builder().requestContext(requestContext).build();

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(mapper.toExecutionCommand(any(), any())).thenReturn(command);
        Mockito.when(service.streamV2(command)).thenReturn(Flux.just(ChatStreamEvent.of(
                ChatStreamEventType.RUN_STARTED,
                Map.of("runId", "run-conversation"))));

        WebTestClient client = client(service, featureFlagService, extractor, mapper);

        client.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "conversationId": "101",
                          "messages": [{"role":"user","content":"append"}],
                          "model": "gpt-5-mini",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_EVENT_STREAM)
                .expectBody(String.class);

        ArgumentCaptor<ChatRequestDto> requestCaptor = ArgumentCaptor.forClass(ChatRequestDto.class);
        Mockito.verify(mapper).toExecutionCommand(requestCaptor.capture(), any());
        assertEquals("101", requestCaptor.getValue().getConversationId());
        Mockito.verify(service).streamV2(command);
        Mockito.verify(service, Mockito.never()).stream(command);
    }

    /**
     * 验证请求映射阶段的非法输入会落到全局异常处理，而不是在 controller 内吞掉。
     */
    @Test
    void shouldUseGlobalExceptionHandlerWhenRequestIsInvalid() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-invalid", "request-invalid", null, null, null, Map.of(), Map.of()));
        Mockito.when(mapper.toExecutionCommand(any(), any()))
                .thenThrow(new BizException(ErrorCodes.INVALID_REQUEST, "messages must not be empty"));

        WebTestClient client = client(service, featureFlagService, extractor, mapper);

        client.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "messages": []
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.code").isEqualTo(ErrorCodes.INVALID_REQUEST)
                .jsonPath("$.message").isEqualTo("messages must not be empty");

        Mockito.verifyNoInteractions(service);
    }

    /**
     * 验证默认 legacy 路由策略会直接拒绝 `/api/chat`，避免误入 Spring chat 链路。
     */
    @Test
    void shouldRejectChatRouteWhenSpringFlagIsDisabled() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(false);

        WebTestClient client = client(service, featureFlagService, extractor, mapper);

        client.post()
                .uri("/api/chat")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "messages": [],
                          "model": "gpt-5-mini",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isNotFound()
                .expectHeader().contentTypeCompatibleWith(MediaType.TEXT_PLAIN)
                .expectBody(String.class)
                .value(body -> assertEquals(
                        "Spring chat route is disabled when bolt.backend.route-policy.chat=legacy",
                        body));

        Mockito.verify(featureFlagService).useSpringForChat();
        Mockito.verifyNoInteractions(service, extractor, mapper);
    }

    /**
     * 验证公开 cancel 接口只写运行态取消信号，长期终态仍交给正在运行的 stream 处理。
     */
    @Test
    void shouldMarkChatRunCancelled() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);
        ChatRunStateGateway stateGateway = Mockito.mock(ChatRunStateGateway.class);

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);

        WebTestClient client = client(service, featureFlagService, extractor, mapper, stateGateway);

        client.post()
                .uri("/api/chat/runs/42/cancel")
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.runId").isEqualTo("42")
                .jsonPath("$.cancellationRequested").isEqualTo(true);

        Mockito.verify(stateGateway).markCancelled("42");
        Mockito.verifyNoInteractions(service, extractor, mapper);
    }

    /**
     * observation POST 必须走 `/api/chat` 主入口族路由，并返回 step 四态确认结果。
     */
    @Test
    void shouldSubmitObservationBatch() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);
        ChatObservationApiMapper observationMapper = new ChatObservationApiMapper();

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);
        Mockito.when(service.submitObservation(any())).thenReturn(AgentObservationAcceptResult.builder()
                .runId("42")
                .stepIndex(1)
                .batchId("batch-1")
                .duplicate(false)
                .stepStatus(AgentStepStatus.COMPLETED)
                .build());

        WebTestClient client = client(service, featureFlagService, extractor, mapper, Mockito.mock(ChatRunStateGateway.class), observationMapper);

        client.post()
                .uri("/api/chat/runs/42/observations")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "stepIndex": 1,
                          "batchId": "batch-1",
                          "results": [
                            {
                              "actionId": "action-1",
                              "status": "success",
                              "summary": "Wrote src/App.tsx"
                            }
                          ]
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.runId").isEqualTo("42")
                .jsonPath("$.stepIndex").isEqualTo(1)
                .jsonPath("$.batchId").isEqualTo("batch-1")
                .jsonPath("$.duplicate").isEqualTo(false)
                .jsonPath("$.stepStatus").isEqualTo("COMPLETED");

        Mockito.verify(service).submitObservation(any(AgentObservationSubmitCommand.class));
    }

    private WebTestClient client(
            ChatApplicationService service,
            FeatureFlagService featureFlagService,
            RequestContextExtractor extractor,
            ChatApiMapper mapper) {
        return client(service, featureFlagService, extractor, mapper, Mockito.mock(ChatRunStateGateway.class), new ChatObservationApiMapper());
    }

    private WebTestClient client(
            ChatApplicationService service,
            FeatureFlagService featureFlagService,
            RequestContextExtractor extractor,
            ChatApiMapper mapper,
            ChatRunStateGateway stateGateway) {
        return client(service, featureFlagService, extractor, mapper, stateGateway, new ChatObservationApiMapper());
    }

    private WebTestClient client(
            ChatApplicationService service,
            FeatureFlagService featureFlagService,
            RequestContextExtractor extractor,
            ChatApiMapper mapper,
            ChatRunStateGateway stateGateway,
            ChatObservationApiMapper observationApiMapper) {
        return WebTestClient.bindToController(new ChatController(
                        service,
                        featureFlagService,
                        extractor,
                        mapper,
                        observationApiMapper,
                        new SseResponseWriter(new BoltContractStreamSerializer(new ObjectMapper(), new CredentialRedactor())),
                        new TypedSseResponseWriter(new ObjectMapper()),
                        stateGateway))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();
    }
}
