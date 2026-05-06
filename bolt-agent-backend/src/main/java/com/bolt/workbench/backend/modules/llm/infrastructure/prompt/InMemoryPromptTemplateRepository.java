package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 当前阶段直接以内存固化模板，后续可平滑替换为外部存储。
 */
public class InMemoryPromptTemplateRepository implements PromptTemplateRepository {

    private final Map<String, PromptTemplate> templates;

    public InMemoryPromptTemplateRepository() {
        this(PromptTemplates.builtIns());
    }

    public InMemoryPromptTemplateRepository(Iterable<PromptTemplate> templates) {
        Map<String, PromptTemplate> templateMap = new LinkedHashMap<>();
        for (PromptTemplate template : templates) {
            templateMap.put(template.getId().value(), template);
        }
        this.templates = Map.copyOf(templateMap);
    }

    @Override
    public Optional<PromptTemplate> findById(PromptTemplateId id) {
        return Optional.ofNullable(templates.get(id.value()));
    }

    @Override
    public List<PromptTemplate> findAll() {
        return List.copyOf(templates.values());
    }
}
