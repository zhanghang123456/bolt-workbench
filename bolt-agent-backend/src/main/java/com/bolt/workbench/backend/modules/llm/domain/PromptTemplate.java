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
     * 标记内置模板期望的渲染器，seed 到 DB 后仍保持 RAW / 占位符语义一致。
     */
    private PromptRendererType rendererType = PromptRendererType.SIMPLE_PLACEHOLDER;
    /**
     * 标记模板来源版本，供 ContextSnapshot 等链路做可追溯记录。
     */
    private String version;

    /**
     * 兼容旧构造调用，未显式传 renderer 时沿用简单占位符渲染。
     */
    public PromptTemplate(PromptTemplateId id, PromptTemplateType type, String content, String version) {
        this(id, type, content, PromptRendererType.SIMPLE_PLACEHOLDER, version);
    }

    /**
     * 兼容旧构造调用，未显式传版本时按 unknown 降级。
     */
    public PromptTemplate(PromptTemplateId id, PromptTemplateType type, String content) {
        this(id, type, content, PromptRendererType.SIMPLE_PLACEHOLDER, "unknown");
    }
}
