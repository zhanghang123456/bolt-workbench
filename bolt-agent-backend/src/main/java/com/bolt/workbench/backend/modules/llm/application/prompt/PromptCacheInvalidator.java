package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;

/**
 * Prompt 缓存失效抽象。发布、回滚、禁用 binding 后必须调用。
 */
public interface PromptCacheInvalidator {

    void invalidateTemplate(PromptTemplateId templateId);
}
