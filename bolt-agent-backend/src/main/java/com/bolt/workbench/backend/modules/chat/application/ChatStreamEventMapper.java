package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.AnnotationEventDto;
import com.bolt.workbench.backend.contract.dto.stream.DoneEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ErrorEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.contract.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.contract.dto.stream.UsageEventDto;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 统一把 chat 语义片段映射为流 DTO，避免工厂直接散落构造细节。
 */
@Component
public class ChatStreamEventMapper {

    /**
     * token 事件保持纯文本输出，确保 boltArtifact 与 boltAction 仍走 assistant token 通道。
     */
    public StreamEventDto token(String traceId, String token) {
        return new TokenEventDto(traceId, Instant.now(), token);
    }

    /**
     * annotation 事件固定走 message annotation 通道，保证 chatSummary/codeContext 可被旧前端识别。
     */
    public StreamEventDto annotation(String traceId, String type, Map<String, Object> payload) {
        Map<String, Object> safePayload = payload == null ? Map.of() : new LinkedHashMap<>(payload);
        return new AnnotationEventDto(traceId, Instant.now(), type, safePayload);
    }

    /**
     * 2.2 兼容 metadata annotation：旧前端未知 type 可忽略，新前端可绑定服务端会话事实。
     */
    public StreamEventDto chatRunMetadata(String traceId, Map<String, Object> payload) {
        return annotation(traceId, "chatRun", payload);
    }

    /**
     * usage 事件固定走 message annotation 通道，供旧前端读取累计 token 统计。
     */
    public StreamEventDto usage(String traceId, int promptTokens, int completionTokens, int totalTokens) {
        return new UsageEventDto(traceId, Instant.now(), promptTokens, completionTokens, totalTokens);
    }

    /**
     * error 事件只暴露安全 message/code，供 started 后失败走流内终止路径。
     */
    public StreamEventDto error(String traceId, String code, String message, Map<String, Object> details) {
        return new ErrorEventDto(traceId, Instant.now(), code, message, details == null ? Map.of() : new LinkedHashMap<>(details));
    }

    /**
     * done 事件补齐 finish reason 与 usage，确保 onFinish 可读取最终累计结果。
     */
    public StreamEventDto done(String traceId, String finishReason, int promptTokens, int completionTokens, int totalTokens) {
        return new DoneEventDto(traceId, Instant.now(), finishReason, promptTokens, completionTokens, totalTokens);
    }
}
