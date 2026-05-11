package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import com.bolt.workbench.backend.modules.context.application.ChatSummaryCommand;
import com.bolt.workbench.backend.modules.context.application.ChatSummaryResult;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import org.springframework.stereotype.Component;

/**
 * 将 Context summary 请求桥接到现有 LLM 应用服务，避免 Context 模块直接依赖底层 executor。
 */
@Component
public class LlmChatSummaryGenerator {

    private final LlmCallApplicationService llmCallApplicationService;

    public LlmChatSummaryGenerator(LlmCallApplicationService llmCallApplicationService) {
        this.llmCallApplicationService = llmCallApplicationService;
    }

    /**
     * 统一构造非流式 summary 调用，并把 usage 透传回 Context 模块。
     */
    public ChatSummaryResult generate(ChatSummaryCommand command, String systemPrompt, String userPrompt) {
        LlmExecutionResult result = llmCallApplicationService.execute(LlmExecutionCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(command.getModelSelection())
                .providerName(command.getProviderName())
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(toSummaryOptions(command.getOptions()))
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .build(), ProviderRuntimeUseCase.CHAT_SUMMARY);

        return ChatSummaryResult.builder()
                .summary(result.getText())
                .usage(result.getUsage())
                .build();
    }

    private LlmExecutionOptions toSummaryOptions(LlmExecutionOptions requestedOptions) {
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
