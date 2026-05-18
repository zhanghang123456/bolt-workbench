package com.bolt.workbench.backend.modules.context.infrastructure.llm;

import com.bolt.workbench.backend.modules.context.application.FileContextSelectionCommand;
import com.bolt.workbench.backend.modules.context.application.FileContextSelectionFallbackExhaustedException;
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
 * 将文件选择请求桥接到现有 LLM 应用服务，避免 Context 模块直接依赖底层 executor。
 */
@Component
public class LlmFileContextSelector {

    private final LlmCallApplicationService llmCallApplicationService;
    private final ProviderTaskFallbackService providerTaskFallbackService;

    @Autowired
    public LlmFileContextSelector(
            LlmCallApplicationService llmCallApplicationService,
            ProviderTaskFallbackService providerTaskFallbackService) {
        this.llmCallApplicationService = llmCallApplicationService;
        this.providerTaskFallbackService = providerTaskFallbackService;
    }

    public LlmFileContextSelector(LlmCallApplicationService llmCallApplicationService) {
        this(llmCallApplicationService, null);
    }

    /**
     * 统一构造非流式文件选择请求；主模型失败后按配置尝试备用模型。
     */
    public LlmExecutionResult select(FileContextSelectionCommand command, String systemPrompt, String userPrompt) {
        try {
            LlmExecutionResult result = llmCallApplicationService.execute(
                    toExecutionCommand(command, command.getModelSelection(), command.getProviderName(), systemPrompt, userPrompt),
                    ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION);
            recordOutcome(command, null, ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED, null, "primary-succeeded");
            return result;
        } catch (Throwable primaryError) {
            return selectWithBackup(command, systemPrompt, userPrompt, primaryError);
        }
    }

    private LlmExecutionResult selectWithBackup(
            FileContextSelectionCommand command,
            String systemPrompt,
            String userPrompt,
            Throwable primaryError) {
        ProviderFailureCategory primaryFailure = classify(primaryError);
        ModelSelection backupSelection = resolveBackupSelection(command);
        if (backupSelection == null) {
            throw primaryError instanceof RuntimeException runtimeException
                    ? runtimeException
                    : new IllegalStateException(primaryError);
        }
        try {
            LlmExecutionResult result = llmCallApplicationService.execute(
                    toExecutionCommand(command, backupSelection, backupSelection.getProvider(), systemPrompt, userPrompt),
                    ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION);
            recordOutcome(command, backupSelection, ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED, primaryFailure, "backup-succeeded");
            return result;
        } catch (Throwable backupError) {
            throw new FileContextSelectionFallbackExhaustedException(
                    "Context file selection backup failed",
                    backupSelection,
                    backupError);
        }
    }

    private LlmExecutionCommand toExecutionCommand(
            FileContextSelectionCommand command,
            ModelSelection modelSelection,
            String providerName,
            String systemPrompt,
            String userPrompt) {
        return LlmExecutionCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(modelSelection)
                .providerName(providerName)
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(toSelectionOptions(command.getOptions()))
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .build();
    }

    private ModelSelection resolveBackupSelection(FileContextSelectionCommand command) {
        if (providerTaskFallbackService == null) {
            return null;
        }
        return providerTaskFallbackService.resolveBackupSelection(
                        ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION,
                        null,
                        command == null ? null : command.getModelSelection(),
                        command == null ? null : command.getProviderName())
                .orElse(null);
    }

    /**
     * 记录主路径或备用成功 outcome，最终启发式 outcome 由上层选择服务记录。
     */
    private void recordOutcome(
            FileContextSelectionCommand command,
            ModelSelection backupSelection,
            ProviderTaskFallbackOutcome outcome,
            ProviderFailureCategory failureCategory,
            String reason) {
        if (providerTaskFallbackService == null) {
            return;
        }
        providerTaskFallbackService.recordOutcome(
                command == null ? null : command.getRequestContext(),
                ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION,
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

    /**
     * 文件选择固定走非流式、无工具调用路径，并复用调用方传入的模型参数。
     */
    private LlmExecutionOptions toSelectionOptions(LlmExecutionOptions requestedOptions) {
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
