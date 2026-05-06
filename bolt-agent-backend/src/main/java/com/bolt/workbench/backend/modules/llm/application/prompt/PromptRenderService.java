package com.bolt.workbench.backend.modules.llm.application.prompt;

/**
 * 统一 Prompt 渲染服务。
 */
public interface PromptRenderService {

    PromptRenderResult render(PromptRenderCommand command);
}
