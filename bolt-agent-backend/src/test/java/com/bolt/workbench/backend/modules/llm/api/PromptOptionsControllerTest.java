package com.bolt.workbench.backend.modules.llm.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.llm.api.dto.prompt.ChatPromptOptionDto;
import com.bolt.workbench.backend.modules.llm.api.dto.prompt.ChatPromptOptionsResponseDto;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * PromptOptionsController 单元测试：锁定前端 Settings 依赖的只读 profile 元数据。
 */
class PromptOptionsControllerTest {

    /**
     * 校验默认/original/optimized 三个 profile 与后端模板 key 的映射。
     */
    @Test
    void shouldReturnChatPromptProfiles() {
        ChatPromptOptionsResponseDto response = new PromptOptionsController().chatOptions();
        List<ChatPromptOptionDto> options = response.options();

        assertEquals(3, options.size());
        assertEquals("default", options.get(0).id());
        assertEquals("chat.main.system", options.get(0).templateKey());
        assertTrue(options.get(0).isDefault());
        assertEquals("original", options.get(1).id());
        assertEquals("chat.main.system.original", options.get(1).templateKey());
        assertEquals("optimized", options.get(2).id());
        assertEquals("chat.main.system.optimized", options.get(2).templateKey());
    }
}
