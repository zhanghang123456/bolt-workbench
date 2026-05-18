package com.bolt.workbench.backend.modules.chat.application.projectaction;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 把 ProjectAction 语义片段映射为流 DTO，集中处理事件名/payload 形态。
 * 业务校验（路径、字节数、高风险命令等）延后到 T04 校验器；本 mapper 只负责事实组装。
 */
@Component
public class ProjectActionStreamEventMapper {

    /**
     * 构造 `artifact.open` 事件，payload 仅承载 title，最小化兼容契约 v1。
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
     * 构造 `artifact.close` 事件，无业务 payload；保留空 map 方便前端统一解构。
     */
    public ProjectActionEventDto artifactClose(
            String traceId,
            String runId,
            String artifactId,
            int sequence) {
        return event(traceId, runId, artifactId, artifactId, sequence, "artifact.close", Map.of());
    }

    /**
     * 构造 `file.open` 事件，operation 在 v1 仅允许 `write`，由调用方负责传入合法值。
     */
    public ProjectActionEventDto fileOpen(
            String traceId,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String filePath,
            String operation) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("filePath", filePath);
        payload.put("operation", operation);
        return event(traceId, runId, artifactId, actionId, sequence, "file.open", payload);
    }

    /**
     * 构造 `file.delta` 事件，文本内容片段；二进制内容不允许走该通道。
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
     * 构造 `file.close` 事件；byteLength 按 UTF-8 计算，sha256 可空。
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
     * 构造 `shell.action` 事件；shell 命令默认要求人工确认。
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
     * 构造 `start.action` 事件；自动执行策略由前端控制，本层不放宽。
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
     * 构造 `action.error` 事件，承载单 action 拒绝/降级原因。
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
     * 通用构造点，避免每个事件重复 new DTO；调用方需保证 sequence 单调递增。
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
