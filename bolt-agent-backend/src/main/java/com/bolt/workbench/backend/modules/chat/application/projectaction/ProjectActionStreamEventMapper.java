package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 将 ProjectAction 结果映射为流式事件 DTO。
 */
@Component
public class ProjectActionStreamEventMapper {

    /**
     * 构造 `artifact.open` 事件。
     */
    public ProjectActionEventDto artifactOpen(
            String traceId,
            String runId,
            String artifactId,
            int sequence,
            String title) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", title);
        return event(traceId, runId, artifactId, artifactId, sequence, "artifact.open", payload);
    }

    /**
     * 构造 `artifact.close` 事件。
     */
    public ProjectActionEventDto artifactClose(
            String traceId,
            String runId,
            String artifactId,
            int sequence) {
        return event(traceId, runId, artifactId, artifactId, sequence, "artifact.close", Map.of());
    }

    /**
     * 构造 `file.open` 事件。
     */
    public ProjectActionEventDto fileOpen(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String filePath) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("filePath", filePath);
        return event(traceId, runId, artifactId, actionId, sequence, "file.open", payload);
    }

    /**
     * 构造 `file.delta` 事件。
     */
    public ProjectActionEventDto fileDelta(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String contentDelta) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("contentDelta", contentDelta);
        return event(traceId, runId, artifactId, actionId, sequence, "file.delta", payload);
    }

    /**
     * 构造 `file.close` 事件。
     */
    public ProjectActionEventDto fileClose(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            long byteLength,
            String sha256) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("byteLength", byteLength);
        if (sha256 != null && !sha256.isBlank()) {
            payload.put("sha256", sha256);
        }
        return event(traceId, runId, artifactId, actionId, sequence, "file.close", payload);
    }

    /**
     * 构造 `shell.action` 事件。
     */
    public ProjectActionEventDto shellAction(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String command,
            boolean requiresApproval) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", command);
        payload.put("requiresApproval", requiresApproval);
        return event(traceId, runId, artifactId, actionId, sequence, "shell.action", payload);
    }

    /**
     * 构造 `start.action` 事件。
     */
    public ProjectActionEventDto startAction(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String command,
            boolean requiresApproval) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", command);
        payload.put("requiresApproval", requiresApproval);
        return event(traceId, runId, artifactId, actionId, sequence, "start.action", payload);
    }

    /**
     * 构造 `action.error` 事件。
     */
    public ProjectActionEventDto actionError(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String code,
            String message) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("code", code);
        payload.put("message", message);
        return event(traceId, runId, artifactId, actionId, sequence, "action.error", payload);
    }

    /**
     * 统一构造流事件 DTO。
     */
    public ProjectActionEventDto event(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String event,
            Map<String, Object> payload) {
        return new ProjectActionEventDto(
                traceId,
                Instant.now(),
                runId,
                artifactId,
                actionId,
                sequence,
                event,
                payload);
    }
}
