package com.bolt.workbench.backend.modules.model.domain.capability;

/**
 * 统一标记模型适配的任务类型，避免能力校验散落在上层模块。
 */
public enum ModelTaskType {

    GENERAL,
    CHAT,
    TOOL_USE,
    STRUCTURED_OUTPUT,
    VISION_ANALYSIS,
    IMAGE_GENERATION,
    EMBEDDING,
    RERANKING,
    REASONING,
    CODING,
    CONTEXT_GROUNDED
}
