package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CompositePromptTemplateRepositoryTest {

    private static final PromptTemplateId TEMPLATE_ID = PromptTemplateId.of("enhancer.system");

    @Test
    void shouldUseDbTemplateWhenDbHasRecord() {
        PromptTemplate dbTemplate = new PromptTemplate(TEMPLATE_ID, PromptTemplateType.SYSTEM, "db-content");
        PromptTemplate memoryTemplate = new PromptTemplate(TEMPLATE_ID, PromptTemplateType.SYSTEM, "memory-content");
        CompositePromptTemplateRepository repository = new CompositePromptTemplateRepository(
                fixed(dbTemplate),
                fixed(memoryTemplate));

        PromptTemplate resolved = repository.getRequired(TEMPLATE_ID);

        assertEquals("db-content", resolved.getContent());
    }

    @Test
    void shouldFallbackToMemoryWhenDbTemplateMissing() {
        PromptTemplate memoryTemplate = new PromptTemplate(TEMPLATE_ID, PromptTemplateType.SYSTEM, "memory-content");
        CompositePromptTemplateRepository repository = new CompositePromptTemplateRepository(
                missing(),
                fixed(memoryTemplate));

        PromptTemplate resolved = repository.getRequired(TEMPLATE_ID);

        assertEquals("memory-content", resolved.getContent());
    }

    @Test
    void shouldFallbackToMemoryWhenDbTemplateContentIsNull() {
        PromptTemplate dbTemplate = new PromptTemplate(TEMPLATE_ID, PromptTemplateType.SYSTEM, null);
        PromptTemplate memoryTemplate = new PromptTemplate(TEMPLATE_ID, PromptTemplateType.SYSTEM, "memory-content");
        CompositePromptTemplateRepository repository = new CompositePromptTemplateRepository(
                fixed(dbTemplate),
                fixed(memoryTemplate));

        PromptTemplate resolved = repository.getRequired(TEMPLATE_ID);

        assertEquals("memory-content", resolved.getContent());
    }

    @Test
    void shouldFallbackToMemoryWhenDbLookupThrows() {
        PromptTemplate memoryTemplate = new PromptTemplate(TEMPLATE_ID, PromptTemplateType.SYSTEM, "memory-content");
        CompositePromptTemplateRepository repository = new CompositePromptTemplateRepository(
                failing(),
                fixed(memoryTemplate));

        Optional<PromptTemplate> resolved = repository.findById(TEMPLATE_ID);

        assertTrue(resolved.isPresent());
        assertEquals("memory-content", resolved.get().getContent());
    }

    @Test
    void shouldFallbackToEmergencyDefaultWhenDbAndMemoryMiss() {
        CompositePromptTemplateRepository repository = new CompositePromptTemplateRepository(
                missing(),
                missing());

        PromptTemplate resolved = repository.getRequired(TEMPLATE_ID);

        assertEquals("emergency-default", resolved.getVersion());
        assertTrue(resolved.getContent().contains("helpful AI assistant"));
    }

    /**
     * 构建固定返回仓储，聚焦验证组合仓储选择逻辑。
     */
    private static PromptTemplateRepository fixed(PromptTemplate template) {
        return id -> Optional.of(template);
    }

    /**
     * 构建固定缺失仓储，模拟 DB 未配置模板的场景。
     */
    private static PromptTemplateRepository missing() {
        return id -> Optional.empty();
    }

    /**
     * 构建固定异常仓储，模拟 DB 不可用时的降级路径。
     */
    private static PromptTemplateRepository failing() {
        return id -> {
            throw new IllegalStateException("db unavailable");
        };
    }
}
