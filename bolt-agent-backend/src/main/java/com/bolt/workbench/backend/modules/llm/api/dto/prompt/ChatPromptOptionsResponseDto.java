package com.bolt.workbench.backend.modules.llm.api.dto.prompt;

import java.util.List;

/**
 * Chat prompt 选择器响应。
 */
public record ChatPromptOptionsResponseDto(List<ChatPromptOptionDto> options) {
}
