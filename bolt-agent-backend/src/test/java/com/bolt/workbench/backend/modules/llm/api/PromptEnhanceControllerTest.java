package com.bolt.workbench.backend.modules.llm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.web.GlobalExceptionHandler;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.llm.api.mapper.LlmExceptionMapper;
import com.bolt.workbench.backend.modules.llm.api.mapper.PromptEnhanceApiMapper;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhanceApplicationService;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhanceCommand;
import com.bolt.workbench.backend.modules.llm.infrastructure.stream.PlainTextTokenStreamWriter;
import com.bolt.workbench.backend.modules.llm.infrastructure.stream.RawTokenFluxAdapter;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.MediaType;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Flux;

class PromptEnhanceControllerTest {

    /**
     * 新接口必须返回 raw text chunk stream，不输出 data:/event:/JSON wrapper。
     */
    @Test
    void shouldReturnRawTextPromptEnhancementStream() {
        PromptEnhanceApplicationService service = Mockito.mock(PromptEnhanceApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        RequestContext requestContext = new RequestContext("trace-enhance", "request-enhance", null, null, null, java.util.Map.of(), java.util.Map.of());
        Mockito.when(extractor.extract(any())).thenReturn(requestContext);
        Mockito.when(service.enhance(any())).thenReturn(Flux.just("hel", "lo"));

        WebTestClient client = client(service, extractor);

        String body = client.post()
                .uri("/api/prompt/enhance")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "prompt": "polish this prompt",
                          "model": "gpt-4.1",
                          "provider": { "name": "OpenAI" }
                        }
                        """)
                .exchange()
                .expectStatus().isOk()
                .expectHeader().contentType("text/plain;charset=UTF-8")
                .expectBody(String.class)
                .returnResult()
                .getResponseBody();

        assertEquals("hello", body);
        ArgumentCaptor<PromptEnhanceCommand> commandCaptor = ArgumentCaptor.forClass(PromptEnhanceCommand.class);
        Mockito.verify(service).enhance(commandCaptor.capture());
        assertSame(requestContext, commandCaptor.getValue().getRequestContext());
        assertEquals("polish this prompt", commandCaptor.getValue().getPrompt());
        assertEquals("OpenAI", commandCaptor.getValue().getProviderName());
    }

    /**
     * preflight 失败时应继续返回纯文本错误，避免前端逐字写回链路收到 JSON wrapper。
     */
    @Test
    void shouldReturnPlainTextErrorWhenPromptEnhancePreflightFails() {
        PromptEnhanceApplicationService service = Mockito.mock(PromptEnhanceApplicationService.class);
        RequestContextExtractor extractor = Mockito.mock(RequestContextExtractor.class);
        Mockito.when(extractor.extract(any())).thenReturn(new RequestContext("trace-fail", "request-fail", null, null, null, java.util.Map.of(), java.util.Map.of()));
        Mockito.when(service.enhance(any())).thenThrow(new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key"));

        WebTestClient client = client(service, extractor);

        String body = client.post()
                .uri("/api/prompt/enhance")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "prompt": "polish this prompt",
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
    }

    /**
     * prompt 为空时应在边界层返回 400，避免空输入进入增强服务。
     */
    @Test
    void shouldValidatePromptField() {
        WebTestClient client = client(
                Mockito.mock(PromptEnhanceApplicationService.class),
                Mockito.mock(RequestContextExtractor.class));

        client.post()
                .uri("/api/prompt/enhance")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("""
                        {
                          "prompt": " "
                        }
                        """)
                .exchange()
                .expectStatus().isBadRequest();
    }

    private WebTestClient client(
            PromptEnhanceApplicationService service,
            RequestContextExtractor extractor) {
        return WebTestClient.bindToController(new PromptEnhanceController(
                        service,
                        new PromptEnhanceApiMapper(),
                        extractor,
                        new PlainTextTokenStreamWriter(new RawTokenFluxAdapter()),
                        new LlmExceptionMapper()))
                .controllerAdvice(new GlobalExceptionHandler())
                .build();
    }
}
