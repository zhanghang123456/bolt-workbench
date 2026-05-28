package com.bolt.workbench.backend.modules.llm.domain.stream;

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

    public static LlmStreamEvent finish(String finishReason) {
        return builder().type(Type.FINISH).finishReason(finishReason).build();
    }

    public static LlmStreamEvent error(String code, String message) {
        return builder().type(Type.ERROR).errorCode(code).errorMessage(message).build();
    }
}
