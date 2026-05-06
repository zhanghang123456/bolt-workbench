package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;

/**
 * 集中定义 Context 模块可复用的 prompt 模板 ID，避免后续服务层散落字符串常量。
 */
public final class ContextPromptTemplateIds {

    public static final PromptTemplateId CHAT_SUMMARY = PromptTemplateId.of("context.chat-summary");
    public static final PromptTemplateId FILE_SELECTION = PromptTemplateId.of("context.file-selection");
    public static final PromptTemplateId BUFFER_UPDATE = PromptTemplateId.of("context.buffer-update");

    private ContextPromptTemplateIds() {
    }
}
