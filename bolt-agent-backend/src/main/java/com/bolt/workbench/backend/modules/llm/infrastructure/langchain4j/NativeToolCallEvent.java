package com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j;

/**
 * T07 Block 8 预留载体：承载 LLM 返回的单条原生 tool 调用片段。
 * 当前仅供 streaming executor 重载占位，后续 native tool 流式落地时再补充字段语义。
 */
public record NativeToolCallEvent(String toolCallId, String toolName, String argumentsJson) {
}
