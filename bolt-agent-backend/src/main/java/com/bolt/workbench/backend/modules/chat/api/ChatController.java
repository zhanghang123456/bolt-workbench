package com.bolt.workbench.backend.modules.chat.api;

import com.bolt.workbench.backend.common.flag.FeatureFlagService;
import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.infrastructure.web.RequestContextExtractor;
import com.bolt.workbench.backend.infrastructure.web.TypedSseResponseWriter;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRunCancelResponseDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.chat.api.dto.toolresult.ChatToolResultRequestDto;
import com.bolt.workbench.backend.modules.chat.api.dto.toolresult.ChatToolResultResponseDto;
import com.bolt.workbench.backend.modules.chat.api.mapper.ChatApiMapper;
import com.bolt.workbench.backend.modules.chat.api.mapper.toolresult.ChatToolResultApiMapper;
import com.bolt.workbench.backend.modules.chat.application.ChatApplicationService;
import com.bolt.workbench.backend.modules.chat.application.state.ChatRunStateGateway;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.core.io.buffer.DataBuffer;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

/**
 * `/api/chat` 只负责提取上下文、映射命令并把事件流交给 typed SSE v2 writer。
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private static final String CHAT_ROUTE_DISABLED_MESSAGE = "Spring chat route is disabled when bolt.backend.route-policy.chat=legacy";

    private final ChatApplicationService chatApplicationService;
    private final FeatureFlagService featureFlagService;
    private final RequestContextExtractor requestContextExtractor;
    private final ChatApiMapper chatApiMapper;
    private final ChatToolResultApiMapper chatToolResultApiMapper;
    private final TypedSseResponseWriter typedSseResponseWriter;
    private final ChatRunStateGateway chatRunStateGateway;

    /**
     * 保持 controller 仅做接线，不在这里展开 summary、provider 或 continuation 细节。
     */
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Mono<Void> chat(@RequestBody Mono<ChatRequestDto> requestBody, ServerWebExchange exchange) {
        if (!featureFlagService.useSpringForChat()) {
            return writeRouteDisabled(exchange);
        }
        RequestContext requestContext = requestContextExtractor.extract(exchange);
        return requestBody
                .switchIfEmpty(Mono.error(new BizException(ErrorCodes.INVALID_REQUEST, "Request body is required")))
                .map(request -> chatApiMapper.toExecutionCommand(request, requestContext))
                .flatMap(command -> typedSseResponseWriter.write(exchange.getResponse(), chatApplicationService.streamV2(command)));
    }

    /**
     * 写入 ChatRun 取消信号；真正终态仍由运行中的 stream 轮询到取消后落库。
     */
    @PostMapping(path = "/runs/{runId}/cancel", produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ChatRunCancelResponseDto> cancelRun(@PathVariable String runId) {
        if (!featureFlagService.useSpringForChat()) {
            return Mono.error(new BizException(ErrorCodes.ROUTE_NOT_ENABLED, CHAT_ROUTE_DISABLED_MESSAGE));
        }
        String normalizedRunId = requireText(runId, "runId is required").trim();
        return Mono.fromRunnable(() -> chatRunStateGateway.markCancelled(normalizedRunId))
                .subscribeOn(Schedulers.boundedElastic())
                .thenReturn(new ChatRunCancelResponseDto(normalizedRunId, true));
    }

    /**
     * tool-results 回传只做 DTO 映射与应用层调用，幂等与步进校验统一交给 react 子层。
     */
    @PostMapping(path = "/runs/{runId}/tool-results", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public Mono<ChatToolResultResponseDto> submitToolResults(
            @PathVariable String runId,
            @RequestBody Mono<ChatToolResultRequestDto> requestBody) {
        if (!featureFlagService.useSpringForChat()) {
            return Mono.error(new BizException(ErrorCodes.ROUTE_NOT_ENABLED, CHAT_ROUTE_DISABLED_MESSAGE));
        }
        return requestBody
                .switchIfEmpty(Mono.error(new BizException(ErrorCodes.INVALID_REQUEST, "Request body is required")))
                .map(request -> chatToolResultApiMapper.toSubmitCommand(runId, request))
                .map(chatApplicationService::submitToolResults)
                .map(chatToolResultApiMapper::toResponse);
    }

    /**
     * legacy 模式下直接拒绝当前 Spring chat 路由，避免请求误入未启用链路。
     */
    private Mono<Void> writeRouteDisabled(ServerWebExchange exchange) {
        exchange.getResponse().setStatusCode(HttpStatus.NOT_FOUND);
        exchange.getResponse().getHeaders().setContentType(MediaType.TEXT_PLAIN);
        DataBuffer body = exchange.getResponse()
                .bufferFactory()
                .wrap(CHAT_ROUTE_DISABLED_MESSAGE.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return exchange.getResponse().writeWith(Mono.just(body));
    }
}
