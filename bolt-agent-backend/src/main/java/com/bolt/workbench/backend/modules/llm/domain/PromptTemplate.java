package com.bolt.workbench.backend.modules.llm.domain;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Prompt 模板实体，保存阶段内置模板的类型与原始内容。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PromptTemplate {

    private PromptTemplateId id;
    private PromptTemplateType type;
    private String content;
    /**
     * 标记模板来源版本，供 ContextSnapshot 等链路做可追溯记录。
     */
    private String version;

    /**
     * 兼容旧构造调用，未显式传版本时按 unknown 降级。
     */
    public PromptTemplate(PromptTemplateId id, PromptTemplateType type, String content) {
        this(id, type, content, "unknown");
    }
}
