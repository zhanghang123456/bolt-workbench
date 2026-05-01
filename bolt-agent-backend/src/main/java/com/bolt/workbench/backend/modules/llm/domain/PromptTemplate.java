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
}
