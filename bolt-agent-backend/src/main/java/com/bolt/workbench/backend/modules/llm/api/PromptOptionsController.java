package com.bolt.workbench.backend.modules.llm.api;

import com.bolt.workbench.backend.modules.llm.api.dto.prompt.ChatPromptOptionDto;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.ChatPromptOptionsResponseDto;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 公开只读 Prompt 选项接口，供前端选择后端 chat prompt profile。
 */
@RestController
@RequestMapping("/api/prompts")
public class PromptOptionsController {

    /**
     * 返回可选 Chat prompt profile 元数据；内容仍由后端 registry 在请求时解析。
     */
    @GetMapping("/chat-options")
    public ChatPromptOptionsResponseDto chatOptions() {
        return new ChatPromptOptionsResponseDto(List.of(
                new ChatPromptOptionDto(
                        "default",
                        "Default Backend Prompt",
                        "Backend-managed Bolt artifact prompt for normal build mode.",
                        PromptTemplates.CHAT_MAIN_SYSTEM_ID.value(),
                        true),
                new ChatPromptOptionDto(
                        "original",
                        "Original Compatibility Prompt",
                        "Backend profile that favors legacy Bolt behavior and explicit project artifacts.",
                        PromptTemplates.CHAT_MAIN_SYSTEM_ORIGINAL_ID.value(),
                        false),
                new ChatPromptOptionDto(
                        "optimized",
                        "Optimized Backend Prompt",
                        "Backend profile that keeps prose compact while preserving artifact strictness.",
                        PromptTemplates.CHAT_MAIN_SYSTEM_OPTIMIZED_ID.value(),
                        false)));
    }
}
