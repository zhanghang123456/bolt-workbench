package com.bolt.workbench.backend.modules.chat.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.infrastructure.web.TypedSseResponseWriter;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.chat.api.mapper.ChatApiMapper;
import com.bolt.workbench.backend.modules.chat.api.mapper.toolresult.ChatToolResultApiMapper;
import com.bolt.workbench.backend.modules.chat.application.ChatApplicationService;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentStepStatus;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.toolresult.AgentToolResultSubmitCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEventType;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

class ChatControllerTest {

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

    @Test
    void shouldSubmitToolResults() {
        ChatApplicationService service = Mockito.mock(ChatApplicationService.class);
        FeatureFlagService featureFlagService = Mockito.mock(FeatureFlagService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        ChatApiMapper mapper = Mockito.mock(ChatApiMapper.class);
        ChatToolResultApiMapper toolResultMapper = new ChatToolResultApiMapper();

        Mockito.when(featureFlagService.useSpringForChat()).thenReturn(true);
        Mockito.when(service.submitToolResults(any())).thenReturn(AgentToolResultAcceptResult.builder()
                .runId("42")
                .stepIndex(1)
                .submissionId("run-42-step-1-tools-tool-1")
                .duplicate(false)
                .stepStatus(AgentStepStatus.COMPLETED)
                .build());

        WebTestClient client = client(service, featureFlagService, extractor, mapper, Mockito.mock(ChatRunStateGateway.class), toolResultMapper);

        client.post()
                .uri("/api/chat/runs/42/tool-results")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "stepIndex": 1,
                          "submissionId": "run-42-step-1-tools-tool-1",
                          "toolResults": [
                            {
                              "toolCallId": "tool-1",
                              "toolName": "project_write_file",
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
                .jsonPath("$.submissionId").isEqualTo("run-42-step-1-tools-tool-1")
                .jsonPath("$.duplicate").isEqualTo(false)
                .jsonPath("$.stepStatus").isEqualTo("COMPLETED");

        Mockito.verify(service).submitToolResults(any(AgentToolResultSubmitCommand.class));
    }

    private WebTestClient client(
            ChatApplicationService service,
            FeatureFlagService featureFlagService,
            RequestContextExtractor extractor,
            ChatApiMapper mapper) {
        return client(service, featureFlagService, extractor, mapper, Mockito.mock(ChatRunStateGateway.class), new ChatToolResultApiMapper());
    }

    private WebTestClient client(
            ChatApplicationService service,
            FeatureFlagService featureFlagService,
            RequestContextExtractor extractor,
            ChatApiMapper mapper,
            ChatRunStateGateway stateGateway) {
        return client(service, featureFlagService, extractor, mapper, stateGateway, new ChatToolResultApiMapper());
    }

    private WebTestClient client(
            ChatApplicationService service,
            FeatureFlagService featureFlagService,
            RequestContextExtractor extractor,
            ChatApiMapper mapper,
            ChatRunStateGateway stateGateway,
            ChatToolResultApiMapper toolResultApiMapper) {
        return WebTestClient.bindToController(new ChatController(
                        service,
                        featureFlagService,
                        extractor,
                        mapper,
                        toolResultApiMapper,
                        new TypedSseResponseWriter(new ObjectMapper()),
                        stateGateway))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();
    }
}
