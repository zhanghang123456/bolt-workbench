package com.bolt.workbench.backend.modules.llm.domain.stream;

import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import java.util.Map;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

/**
 * provider normalizer 与 chat 编排层之间的内部 LLM stream 事件，禁止直接暴露给前端。
 */
@Value
@Builder(toBuilder = true)
public class LlmStreamEvent {

    Type type;
    String delta;
    String toolCallId;
    Integer toolCallIndex;
    String toolName;
    String argumentsDelta;
    String finishReason;
    String errorCode;
    String errorMessage;
    LlmUsage usage;
    @Singular("metadata")
    Map<String, Object> metadata;

    public enum Type {
        TEXT_DELTA,
        REASONING_DELTA,
        TOOL_CALL_STARTED,
        TOOL_CALL_ARGUMENTS_DELTA,
        TOOL_CALL_COMPLETED,
        USAGE,
        FINISH,
        ERROR
    }

    /**
     * 普通 assistant 文本 delta；reasoning_content 必须走独立事件。
     */
    public static LlmStreamEvent textDelta(String delta) {
        return builder().type(Type.TEXT_DELTA).delta(delta).build();
    }

    public static LlmStreamEvent reasoningDelta(String delta) {
        return builder().type(Type.REASONING_DELTA).delta(delta).build();
    }

    public static LlmStreamEvent toolCallStarted(String toolCallId, Integer toolCallIndex, String toolName) {
        return builder()
                .type(Type.TOOL_CALL_STARTED)
                .toolCallId(toolCallId)
                .toolCallIndex(toolCallIndex)
                .toolName(toolName)
                .build();
    }

    public static LlmStreamEvent toolCallArgumentsDelta(
            String toolCallId,
            Integer toolCallIndex,
            String toolName,
            String argumentsDelta) {
        return builder()
                .type(Type.TOOL_CALL_ARGUMENTS_DELTA)
                .toolCallId(toolCallId)
                .toolCallIndex(toolCallIndex)
                .toolName(toolName)
                .argumentsDelta(argumentsDelta)
                .build();
    }

    public static LlmStreamEvent toolCallCompleted(
            String toolCallId,
            Integer toolCallIndex,
            String toolName,
            String argumentsJson) {
        return builder()
                .type(Type.TOOL_CALL_COMPLETED)
                .toolCallId(toolCallId)
                .toolCallIndex(toolCallIndex)
                .toolName(toolName)
                .argumentsDelta(argumentsJson)
                .build();
    }

    public static LlmStreamEvent finish(String finishReason) {
        return builder().type(Type.FINISH).finishReason(finishReason).build();
    }

    /**
     * token usage 在内部事件层显式透传，避免 chat/react 主链路只能依赖终态回调猜测用量。
     */
    public static LlmStreamEvent usage(LlmUsage usage) {
        return builder().type(Type.USAGE).usage(usage).build();
    }

    public static LlmStreamEvent error(String code, String message) {
        return builder().type(Type.ERROR).errorCode(code).errorMessage(message).build();
    }
}
