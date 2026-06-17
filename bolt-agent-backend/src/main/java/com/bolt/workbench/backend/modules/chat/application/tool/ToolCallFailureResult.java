package com.bolt.workbench.backend.modules.chat.application.tool;

import java.util.Map;
import lombok.Builder;
import lombok.Getter;

/**
 * 统一表达单次 tool call 的前置失败结果，避免各层散落异常分支或仅凭 action.error 推断语义。
 */
@Getter
@Builder
public class ToolCallFailureResult {

    private boolean success;
    private ToolCallFailureCategory category;
    private String errorCode;
    private String message;
    private boolean retryable;
    private String toolName;
    private String toolCallId;
    private String actionId;
    @Builder.Default
    private Map<String, Object> safeArgumentsSummary = Map.of();

    /**
     * 只有输入层错误允许后端自动合成 tool result，真实工具执行失败仍走 Tool RPC final result 闭环。
     */
    public boolean shouldAutoToolResult() {
        return category == ToolCallFailureCategory.INPUT_SCHEMA_ERROR
                || category == ToolCallFailureCategory.INPUT_SEMANTIC_ERROR;
    }
}
