package com.bolt.workbench.backend.modules.llm.application.prompt;

/**
 * Prompt 版本解析服务，不产生持久化副作用。
 */
public interface PromptResolutionService {

    PromptResolutionResult resolve(PromptResolutionCommand command);
}
