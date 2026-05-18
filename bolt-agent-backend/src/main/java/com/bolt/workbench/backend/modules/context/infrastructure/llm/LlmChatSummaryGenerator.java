package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import com.bolt.workbench.backend.modules.context.application.ChatSummaryCommand;
import com.bolt.workbench.backend.modules.context.application.ChatSummaryResult;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 将 Context summary 请求桥接到现有 LLM 应用服务，避免 Context 模块直接依赖底层 executor。
 */
@Component
public class LlmChatSummaryGenerator {

    private final LlmCallApplicationService llmCallApplicationService;
    private final ProviderTaskFallbackService providerTaskFallbackService;

    @Autowired
    public LlmChatSummaryGenerator(
            LlmCallApplicationService llmCallApplicationService,
            ProviderTaskFallbackService providerTaskFallbackService) {
        this.llmCallApplicationService = llmCallApplicationService;
        this.providerTaskFallbackService = providerTaskFallbackService;
    }

    public LlmChatSummaryGenerator(LlmCallApplicationService llmCallApplicationService) {
        this(llmCallApplicationService, null);
    }

    /**
     * 统一构造非流式 summary 调用；主备均失败时显式返回 skipped。
     */
    public ChatSummaryResult generate(ChatSummaryCommand command, String systemPrompt, String userPrompt) {
        LlmExecutionCommand primaryCommand = toExecutionCommand(command, command.getModelSelection(), command.getProviderName(), systemPrompt, userPrompt);
        try {
            LlmExecutionResult result = llmCallApplicationService.execute(primaryCommand, ProviderRuntimeUseCase.CONTEXT_SUMMARY);
            recordOutcome(command, null, ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED, null, "primary-succeeded");
            return toSummaryResult(result, false);
        } catch (Throwable primaryError) {
            return generateWithBackupOrSkip(command, systemPrompt, userPrompt, primaryError);
        }
    }

    private ChatSummaryResult generateWithBackupOrSkip(
            ChatSummaryCommand command,
            String systemPrompt,
            String userPrompt,
            Throwable primaryError) {
        ProviderFailureCategory primaryFailure = classify(primaryError);
        ModelSelection backupSelection = resolveBackupSelection(command);
        if (backupSelection == null) {
            recordOutcome(command, null, ProviderTaskFallbackOutcome.SUMMARY_SKIPPED, primaryFailure, "backup-not-configured");
            return ChatSummaryResult.builder().skipped(true).build();
        }
        try {
            LlmExecutionResult result = llmCallApplicationService.execute(
                    toExecutionCommand(command, backupSelection, backupSelection.getProvider(), systemPrompt, userPrompt),
                    ProviderRuntimeUseCase.CONTEXT_SUMMARY);
            recordOutcome(command, backupSelection, ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED, primaryFailure, "backup-succeeded");
            return toSummaryResult(result, false);
        } catch (Throwable backupError) {
            recordOutcome(command, backupSelection, ProviderTaskFallbackOutcome.SUMMARY_SKIPPED, classify(backupError), "backup-failed");
            return ChatSummaryResult.builder().skipped(true).build();
        }
    }

    private ChatSummaryResult toSummaryResult(LlmExecutionResult result, boolean skipped) {
        return ChatSummaryResult.builder()
                .summary(result.getText())
                .usage(result.getUsage())
                .skipped(skipped)
                .build();
    }

    private LlmExecutionCommand toExecutionCommand(
            ChatSummaryCommand command,
            ModelSelection modelSelection,
            String providerName,
            String systemPrompt,
            String userPrompt) {
        return LlmExecutionCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(modelSelection)
                .providerName(providerName)
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(toSummaryOptions(command.getOptions()))
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .build();
    }

    private ModelSelection resolveBackupSelection(ChatSummaryCommand command) {
        if (providerTaskFallbackService == null) {
            return null;
        }
        return providerTaskFallbackService.resolveBackupSelection(
                        ProviderRuntimeUseCase.CONTEXT_SUMMARY,
                        null,
                        command == null ? null : command.getModelSelection(),
                        command == null ? null : command.getProviderName())
                .orElse(null);
    }

    private void recordOutcome(
            ChatSummaryCommand command,
            ModelSelection backupSelection,
            ProviderTaskFallbackOutcome outcome,
            ProviderFailureCategory failureCategory,
            String reason) {
        if (providerTaskFallbackService == null) {
            return;
        }
        providerTaskFallbackService.recordOutcome(
                command == null ? null : command.getRequestContext(),
                ProviderRuntimeUseCase.CONTEXT_SUMMARY,
                null,
                command == null ? null : command.getModelSelection(),
                command == null ? null : command.getProviderName(),
                backupSelection,
                outcome,
                failureCategory,
                reason,
                Map.of("streamOutput", false));
    }

    private ProviderFailureCategory classify(Throwable throwable) {
        return providerTaskFallbackService == null ? ProviderFailureCategory.UNKNOWN : providerTaskFallbackService.classify(throwable);
    }

    private LlmExecutionOptions toSummaryOptions(LlmExecutionOptions requestedOptions) {
        if (requestedOptions == null) {
            return LlmExecutionOptions.builder()
                    .toolChoiceNone(true)
                    .streamOutput(false)
                    .build();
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
