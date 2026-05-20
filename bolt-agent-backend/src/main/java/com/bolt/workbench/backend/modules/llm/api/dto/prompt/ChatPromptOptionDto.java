package com.bolt.workbench.backend.modules.llm.api.dto.prompt;

/**
 * 前端 Chat prompt 选择器可展示的后端模板/profile 选项。
 */
public record ChatPromptOptionDto(
        String id,
        String label,
        String description,
        String templateKey,
        boolean isDefault
) {
}
