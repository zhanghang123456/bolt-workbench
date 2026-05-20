package com.bolt.workbench.backend.modules.llm.infrastructure.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;

/**
 * 描述从内存 PromptTemplates 写入数据库所需的 template/version/binding 最小事实。
 */
public record PromptTemplateSeedDescriptor(
        PromptTemplateId templateId,
        PromptTemplateType templateType,
        String name,
        String description,
        String content,
        PromptRendererType rendererType,
        String versionName
) {

    public static PromptTemplateSeedDescriptor from(PromptTemplate template) {
        return new PromptTemplateSeedDescriptor(
                template.getId(),
                template.getType(),
                template.getId().value(),
                "Seeded from in-memory PromptTemplates",
                template.getContent(),
                template.getRendererType(),
                "v1");
    }

    /**
     * 将 seed descriptor 还原为内存模板，保留 renderer 便于测试和后续审计。
     */
    public PromptTemplate toTemplate() {
        return new PromptTemplate(templateId, templateType, content, rendererType, versionName);
    }
}
