package com.bolt.workbench.backend.modules.chat.stream;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 将 Chat 编排语义映射为 typed SSE v2 事件，保持 controller 不直接拼 wire 字段。
 */
@Component
public class ChatStreamV2Mapper {

    /**
     * run.started 只输出 C-Run 允许的安全运行态字段。
     */
    public ChatStreamEvent runStarted(Map<String, Object> runData) {
        return event(ChatStreamEventType.RUN_STARTED, runData);
    }

    /**
     * run.completed 输出 finishReason/usage 等 C-Run 字段，标识业务 run 已完成。
     */
    public ChatStreamEvent runCompleted(Map<String, Object> runData) {
        return event(ChatStreamEventType.RUN_COMPLETED, runData);
    }

    /**
     * message.delta 只承载 assistant 可见文本 delta，不混入 reasoning_content。
     */
    public ChatStreamEvent messageDelta(String messageId, String delta) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "messageId", messageId);
        putIfPresent(data, "delta", delta);
        return event(ChatStreamEventType.MESSAGE_DELTA, data);
    }

    /**
     * message.completed 只输出完成摘要，不重复发送完整 assistant 内容。
     */
    public ChatStreamEvent messageCompleted(String messageId, int contentLength, String finishReason) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "messageId", messageId);
        data.put("contentLength", contentLength);
        putIfPresent(data, "finishReason", finishReason);
        return event(ChatStreamEventType.MESSAGE_COMPLETED, data);
    }

    /**
     * tool.call.started 只暴露 tool id/name/status，不包含 arguments delta。
     */
    public ChatStreamEvent toolCallStarted(String toolCallId, String toolName) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "toolCallId", toolCallId);
        putIfPresent(data, "toolName", toolName);
        data.put("status", "started");
        return event(ChatStreamEventType.TOOL_CALL_STARTED, data);
    }

    /**
     * tool.call.delta 只用于状态展示，不输出完整 arguments 或 provider 原始 delta。
     */
    public ChatStreamEvent toolCallDelta(String toolCallId, String toolName, String status) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "toolCallId", toolCallId);
        putIfPresent(data, "toolName", toolName);
        putIfPresent(data, "status", status);
        return event(ChatStreamEventType.TOOL_CALL_DELTA, data);
    }

    /**
     * tool.call.completed 表示 provider 已结束 tool call，不向前端透出完整 arguments。
     */
    public ChatStreamEvent toolCallCompleted(String toolCallId, String toolName) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "toolCallId", toolCallId);
        putIfPresent(data, "toolName", toolName);
        data.put("status", "completed");
        return event(ChatStreamEventType.TOOL_CALL_COMPLETED, data);
    }

    /**
     * run.failed 只暴露稳定错误摘要，避免泄露 provider raw error 或 Java stack trace。
     */
    public ChatStreamEvent runFailed(String runId, String code, String message, boolean recoverable) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "runId", runId);
        putIfPresent(data, "code", code);
        putIfPresent(data, "message", message);
        data.put("recoverable", recoverable);
        return event(ChatStreamEventType.RUN_FAILED, data);
    }

    /**
     * step 创建后立即输出 started 事件，让前端只围绕四态渲染当前 step。
     */
    public ChatStreamEvent agentStepCreated(String runId, int stepIndex) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "runId", runId);
        data.put("stepIndex", stepIndex);
        data.put("stepStatus", "CREATED");
        return event(ChatStreamEventType.AGENT_STEP_STARTED, data);
    }

    /**
     * tool batch 下发后只进入 waiting_tool_results 事件，不暴露额外中间态名称。
     */
    public ChatStreamEvent agentStepWaitingForToolResults(String runId, int stepIndex, int toolCallCount) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "runId", runId);
        data.put("stepIndex", stepIndex);
        data.put("stepStatus", "WAITING_FOR_OBSERVATION");
        data.put("toolCallCount", toolCallCount);
        return event(ChatStreamEventType.AGENT_STEP_WAITING_TOOL_RESULTS, data);
    }

    /**
     * Tool RPC final batch 到达后显式发出 tool_results_received 事件，但 stepStatus 仍只允许四态中的 COMPLETED。
     */
    public ChatStreamEvent agentStepToolResultsReceived(String runId, int stepIndex) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "runId", runId);
        data.put("stepIndex", stepIndex);
        data.put("stepStatus", "COMPLETED");
        return event(ChatStreamEventType.AGENT_STEP_TOOL_RESULTS_RECEIVED, data);
    }

    /**
     * step 收口事件固定回传四态结果，并在需要时携带 stop reason。
     */
    public ChatStreamEvent agentStepCompleted(String runId, int stepIndex, String stopReason) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "runId", runId);
        data.put("stepIndex", stepIndex);
        data.put("stepStatus", "COMPLETED");
        putIfPresent(data, "stopReason", stopReason);
        return event(ChatStreamEventType.AGENT_STEP_COMPLETED, data);
    }

    /**
     * step 失败仍通过同一个 completed 事件类型收口，但 `stepStatus` 固定写 FAILED。
     */
    public ChatStreamEvent agentStepFailed(String runId, int stepIndex, String stopReason, String failureCode) {
        Map<String, Object> data = new LinkedHashMap<>();
        putIfPresent(data, "runId", runId);
        data.put("stepIndex", stepIndex);
        data.put("stepStatus", "FAILED");
        putIfPresent(data, "stopReason", stopReason);
        putIfPresent(data, "failureCode", failureCode);
        return event(ChatStreamEventType.AGENT_STEP_COMPLETED, data);
    }

    public ChatStreamEvent event(ChatStreamEventType type, Map<String, Object> data) {
        return ChatStreamEvent.of(type, data == null ? Map.of() : data);
    }

    private void putIfPresent(Map<String, Object> data, String key, Object value) {
        if (value != null) {
            data.put(key, value);
        }
    }
}
