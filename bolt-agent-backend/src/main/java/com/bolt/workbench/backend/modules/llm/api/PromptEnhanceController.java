package com.bolt.workbench.backend.modules.llm.api;

import java.nio.charset.StandardCharsets;

import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.llm.api.dto.PromptEnhanceRequestDto;
import com.bolt.workbench.backend.modules.llm.api.mapper.LlmExceptionMapper;
import com.bolt.workbench.backend.modules.llm.api.mapper.PromptEnhanceApiMapper;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhanceApplicationService;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhanceCommand;
import com.bolt.workbench.backend.modules.llm.infrastructure.stream.PlainTextTokenStreamWriter;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/**
 * 新 prompt enhancement 入口保持 raw text chunk stream，但不再暴露 legacy enhancer DTO 与路由名。
 */
@Slf4j
@RestController
@RequestMapping("/api/prompt")
@RequiredArgsConstructor
public class PromptEnhanceController {

    private final PromptEnhanceApplicationService promptEnhanceApplicationService;
    private final PromptEnhanceApiMapper promptEnhanceApiMapper;
    private final RequestContextExtractor requestContextExtractor;
    private final PlainTextTokenStreamWriter plainTextTokenStreamWriter;
    private final LlmExceptionMapper llmExceptionMapper;

    /**
     * 流开始后只输出原始文本 chunk；开始前异常统一映射为可读纯文本错误。
     */
    @PostMapping(path = "/enhance", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Mono<Void> enhance(
            @Valid @RequestBody PromptEnhanceRequestDto request,
            ServerWebExchange exchange) {
        RequestContext requestContext = requestContextExtractor.extract(exchange);
        try {
            PromptEnhanceCommand command = promptEnhanceApiMapper.toCommand(request, requestContext);
            Flux<String> tokens = promptEnhanceApplicationService.enhance(command)
                    .doOnError(error -> log.warn("Prompt enhance stream interrupted", error))
                    .onErrorResume(error -> Flux.empty());
            return plainTextTokenStreamWriter.write(
                    exchange.getResponse(),
                    tokens,
                    new MediaType("text", "plain", StandardCharsets.UTF_8));
        } catch (Exception exception) {
            return writePreflightError(exchange.getResponse(), exception, request, requestContext);
        }
    }

    /**
     * preflight 阶段固定回纯文本错误，避免 JSON wrapper 破坏前端逐字写回链路。
     */
    private Mono<Void> writePreflightError(
            ServerHttpResponse response,
            Throwable throwable,
            PromptEnhanceRequestDto request,
            RequestContext requestContext) {
        LlmExceptionMapper.LegacyErrorMapping errorMapping = llmExceptionMapper.toPreflightError(
                throwable,
                requestContext,
                request == null || request.getProvider() == null ? null : request.getProvider().getName());
        if (errorMapping.getStatus().is5xxServerError()) {
            log.error("Prompt enhance preflight failed", throwable);
        }
        response.setStatusCode(errorMapping.getStatus());
        response.getHeaders().setContentType(new MediaType("text", "plain", StandardCharsets.UTF_8));
        DataBuffer buffer = response.bufferFactory()
                .wrap((errorMapping.getMessage() == null ? "" : errorMapping.getMessage()).getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }
}
