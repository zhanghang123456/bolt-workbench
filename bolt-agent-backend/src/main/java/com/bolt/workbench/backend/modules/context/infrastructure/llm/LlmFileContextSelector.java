package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import com.bolt.workbench.backend.modules.context.application.FileContextSelectionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import org.springframework.stereotype.Component;

/**
 * 将文件选择请求桥接到现有 LLM 应用服务，避免 Context 模块直接依赖底层 executor。
 */
@Component
public class LlmFileContextSelector {

    private final LlmCallApplicationService llmCallApplicationService;

    public LlmFileContextSelector(LlmCallApplicationService llmCallApplicationService) {
        this.llmCallApplicationService = llmCallApplicationService;
    }

    /**
     * 统一构造非流式文件选择请求，并返回原始响应文本与 usage 供上层解析。
     */
    public LlmExecutionResult select(FileContextSelectionCommand command, String systemPrompt, String userPrompt) {
        return llmCallApplicationService.execute(LlmExecutionCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(command.getModelSelection())
                .providerName(command.getProviderName())
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(toSelectionOptions(command.getOptions()))
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .build(), ProviderRuntimeUseCase.CONTEXT_SELECTION);
    }

    /**
     * 文件选择固定走非流式、无工具调用路径，并复用调用方传入的模型参数。
     */
    private LlmExecutionOptions toSelectionOptions(LlmExecutionOptions requestedOptions) {
        if (requestedOptions == null) {
            return new LlmExecutionOptions(null, null, null, true, null, false);
        }
        return LlmExecutionOptions.builder()
                .temperature(requestedOptions.getTemperature())
                .maxTokens(requestedOptions.getMaxTokens())
                .maxCompletionTokens(requestedOptions.getMaxCompletionTokens())
                .toolChoiceNone(requestedOptions.getToolChoiceNone() == null ? true : requestedOptions.getToolChoiceNone())
                .reasoningModel(requestedOptions.getReasoningModel())
                .streamOutput(false)
                .build();
    }
}
