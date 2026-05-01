package com.bolt.workbench.backend.modules.llm.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.modules.llm.api.dto.EnhancePromptRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmCallRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.LlmCallResponseDto;
import com.bolt.workbench.backend.modules.llm.api.mapper.LlmApiMapper;
import com.bolt.workbench.backend.modules.llm.api.mapper.LlmExceptionMapper;
import com.bolt.workbench.backend.modules.llm.application.EnhancePromptApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhancementCommand;
import com.bolt.workbench.backend.modules.llm.infrastructure.stream.PlainTextTokenStreamWriter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 兼容 legacy /api/llmcall 与 /api/enhancer，分别保留 JSON 与 raw text stream 契约。
 */
@Slf4j
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class LlmUtilityController {

    private final LlmCallApplicationService llmCallApplicationService;
    private final EnhancePromptApplicationService enhancePromptApplicationService;
    private final PlainTextTokenStreamWriter plainTextTokenStreamWriter;
    private final RequestContextExtractor requestContextExtractor;
    private final LlmApiMapper llmApiMapper;
    private final LlmExceptionMapper llmExceptionMapper;
    private final ObjectMapper objectMapper;

    /**
     * 默认与显式 false 都走 JSON 分支，并把真实请求上下文注入到应用层命令。
     */
    @PostMapping(path = "/llmcall", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Mono<Void> llmCall(@RequestBody LlmCallRequestDto request, ServerWebExchange exchange) {
        if (Boolean.TRUE.equals(request == null ? null : request.getStreamOutput())) {
            return streamLlmCall(request, exchange);
        }

        RequestContext requestContext = requestContextExtractor.extract(exchange);
        try {
            LlmExecutionCommand command = llmApiMapper.toExecutionCommand(request);
            command.setRequestContext(requestContext);
            return writeJsonResponse(
                    exchange.getResponse(),
                    llmApiMapper.toResponseDto(llmCallApplicationService.execute(command)));
        } catch (Exception exception) {
            return writeLlmCallJsonError(exchange.getResponse(), exception, request, requestContext);
        }
    }

    /**
     * enhancer 固定返回 raw text stream，header 兼容 legacy，但 payload 不做 SSE 包装。
     */
    @PostMapping(path = "/enhancer", consumes = MediaType.APPLICATION_JSON_VALUE)
    public Mono<Void> enhance(@RequestBody EnhancePromptRequestDto request, ServerWebExchange exchange) {
        PromptEnhancementCommand command;
        RequestContext requestContext = requestContextExtractor.extract(exchange);
        try {
            command = llmApiMapper.toPromptEnhancementCommand(request);
            command.setRequestContext(requestContext);
            Flux<String> tokens = enhancePromptApplicationService.enhance(command)
                    .doOnError(error -> log.warn("Enhancer stream interrupted", error))
                    .onErrorResume(error -> Flux.empty());
            return plainTextTokenStreamWriter.write(exchange.getResponse(), tokens, MediaType.TEXT_EVENT_STREAM);
        } catch (Exception exception) {
            return writeEnhancerPreflightError(exchange.getResponse(), exception, request, requestContext);
        }
    }

    /**
     * llmcall 的流式分支保持 legacy raw text 契约，开始后异常只记录并中断。
     */
    private Mono<Void> streamLlmCall(LlmCallRequestDto request, ServerWebExchange exchange) {
        RequestContext requestContext = requestContextExtractor.extract(exchange);
        try {
            LlmExecutionCommand command = llmApiMapper.toExecutionCommand(request);
            command.setRequestContext(requestContext);
            Flux<String> tokens = llmCallApplicationService.stream(command)
                    .doOnError(error -> log.warn("LlmCall stream interrupted", error))
                    .onErrorResume(error -> Flux.empty());
            return plainTextTokenStreamWriter.write(
                    exchange.getResponse(),
                    tokens,
                    new MediaType("text", "plain", StandardCharsets.UTF_8));
        } catch (Exception exception) {
            return writeLlmCallPreflightError(exchange.getResponse(), exception, request, requestContext);
        }
    }

    /**
     * 流开始前的异常按 legacy enhancer 约定映射成纯文本或空响应。
     */
    private Mono<Void> writeEnhancerPreflightError(
            ServerHttpResponse response,
            Throwable throwable,
            EnhancePromptRequestDto request,
            RequestContext requestContext) {
        LlmExceptionMapper.LegacyErrorMapping errorMapping = llmExceptionMapper.toPreflightError(
                throwable,
                requestContext,
                request == null || request.getProvider() == null ? null : request.getProvider().getName());
        if (errorMapping.getStatus().is5xxServerError()) {
            log.error("Enhancer preflight failed", throwable);
            return writeEnhancerEmptyResponse(response, errorMapping.getStatus());
        }
        return writeTextResponse(response, errorMapping.getStatus(), errorMapping.getMessage());
    }

    /**
     * llmcall 流开始前沿用旧接口语义，返回 text/plain 错误而不是 JSON 包装。
     */
    private Mono<Void> writeLlmCallPreflightError(
            ServerHttpResponse response,
            Throwable throwable,
            LlmCallRequestDto request,
            RequestContext requestContext) {
        LlmExceptionMapper.LegacyErrorMapping errorMapping = llmExceptionMapper.toPreflightError(
                throwable,
                requestContext,
                request == null || request.getProvider() == null ? null : request.getProvider().getName());
        if (errorMapping.getStatus().is5xxServerError()) {
            log.error("LlmCall preflight failed", throwable);
            return writeLlmCallEmptyResponse(response, errorMapping.getStatus());
        }
        return writeTextResponse(response, errorMapping.getStatus(), errorMapping.getMessage());
    }

    /**
     * 非流式 llmcall 在控制器本地收口，确保始终返回 legacy JSON error 结构。
     */
    private Mono<Void> writeLlmCallJsonError(
            ServerHttpResponse response,
            Throwable throwable,
            LlmCallRequestDto request,
            RequestContext requestContext) {
        LlmExceptionMapper.LegacyErrorMapping errorMapping = llmExceptionMapper.toLegacyError(
                throwable,
                requestContext,
                request == null || request.getProvider() == null ? null : request.getProvider().getName());
        if (errorMapping.getStatus().is5xxServerError()) {
            log.error("LlmCall json failed", throwable);
        }
        return writeJsonErrorResponse(response, errorMapping);
    }

    /**
     * 仅在流尚未开始前写纯文本错误，避免把 JSON 包装混入 enhancer 响应体。
     */
    private Mono<Void> writeTextResponse(ServerHttpResponse response, HttpStatus status, String body) {
        response.setStatusCode(status);
        response.getHeaders().setContentType(new MediaType("text", "plain", StandardCharsets.UTF_8));
        DataBuffer buffer = response.bufferFactory().wrap((body == null ? "" : body).getBytes(StandardCharsets.UTF_8));
        return response.writeWith(Mono.just(buffer));
    }

    /**
     * JSON 分支显式写回序列化结果，避免同一方法内混合响应类型时被错误协商。
     */
    private Mono<Void> writeJsonResponse(ServerHttpResponse response, LlmCallResponseDto body) {
        try {
            response.setStatusCode(HttpStatus.OK);
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            byte[] bytes = objectMapper.writeValueAsBytes(body);
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException exception) {
            return Mono.error(exception);
        }
    }

    private Mono<Void> writeJsonErrorResponse(
            ServerHttpResponse response,
            LlmExceptionMapper.LegacyErrorMapping errorMapping) {
        try {
            response.setStatusCode(errorMapping.getStatus());
            response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
            byte[] bytes = objectMapper.writeValueAsBytes(toLegacyErrorBody(errorMapping));
            DataBuffer buffer = response.bufferFactory().wrap(bytes);
            return response.writeWith(Mono.just(buffer));
        } catch (JsonProcessingException exception) {
            return Mono.error(exception);
        }
    }

    private Map<String, Object> toLegacyErrorBody(LlmExceptionMapper.LegacyErrorMapping errorMapping) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", errorMapping.getBody().isError());
        body.put("message", errorMapping.getBody().getMessage());
        body.put("statusCode", errorMapping.getBody().getStatusCode());
        body.put("isRetryable", errorMapping.getBody().isRetryable());
        body.put("provider", errorMapping.getBody().getProvider());
        if (errorMapping.getBody().getMetadata() != null) {
            body.put("metadata", errorMapping.getBody().getMetadata());
        }
        return body;
    }

    /**
     * legacy enhancer 的兜底错误保持空 body，前端只把它视为流中断。
     */
    private Mono<Void> writeEnhancerEmptyResponse(ServerHttpResponse response, HttpStatus status) {
        response.setStatusCode(status);
        return response.setComplete();
    }

    /**
     * llmcall 的兜底错误保持空 body，避免在 text stream 失败时混入额外结构。
     */
    private Mono<Void> writeLlmCallEmptyResponse(ServerHttpResponse response, HttpStatus status) {
        response.setStatusCode(status);
        return response.setComplete();
    }
}
