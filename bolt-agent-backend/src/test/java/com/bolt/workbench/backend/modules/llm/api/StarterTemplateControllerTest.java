package com.bolt.workbench.backend.modules.llm.api;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.llm.api.mapper.StarterTemplateApiMapper;
import com.bolt.workbench.backend.modules.llm.application.StarterTemplateSelectionApplicationService;
import com.bolt.workbench.backend.modules.llm.application.StarterTemplateSelectionCommand;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;

class StarterTemplateControllerTest {

    /**
     * controller 必须输出结构化 template/title，并把真实请求上下文透传给应用服务。
     */
    @Test
    void shouldReturnStructuredTemplateSelection() {
        StarterTemplateSelectionApplicationService service = Mockito.mock(StarterTemplateSelectionApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        RequestContext requestContext = new RequestContext("trace-starter", "request-starter", null, null, null, java.util.Map.of(), java.util.Map.of());
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(service.select(any())).thenReturn(new StarterTemplateSelectionApplicationService.StarterTemplateSelectionResult(
                "Vite React",
                "Todo App"));

        WebTestClient client = WebTestClient.bindToController(new StarterTemplateController(
                        service,
                        new StarterTemplateApiMapper(),
                        extractor))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();

        client.post()
                .uri("/api/starter-templates/select")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "Build a todo app",
                          "model": "gpt-4.1",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentTypeCompatibleWith(MediaType.APPLICATION_JSON)
                .expectBody()
                .jsonPath("$.template").isEqualTo("Vite React")
                .jsonPath("$.title").isEqualTo("Todo App")
                .jsonPath("$.text").doesNotExist();

        ArgumentCaptor<StarterTemplateSelectionCommand> commandCaptor = ArgumentCaptor.forClass(StarterTemplateSelectionCommand.class);
        Mockito.verify(service).select(commandCaptor.capture());
        assertSame(requestContext, commandCaptor.getValue().getRequestContext());
    }

    /**
     * message 为空时应直接返回 400，避免空请求进入模型调用。
     */
    @Test
    void shouldValidateRequiredMessageField() {
        StarterTemplateSelectionApplicationService service = Mockito.mock(StarterTemplateSelectionApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);

        WebTestClient client = WebTestClient.bindToController(new StarterTemplateController(
                        service,
                        new StarterTemplateApiMapper(),
                        extractor))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();

        client.post()
                .uri("/api/starter-templates/select")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "message": "  "
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest();

        Mockito.verifyNoInteractions(service);
    }
}
