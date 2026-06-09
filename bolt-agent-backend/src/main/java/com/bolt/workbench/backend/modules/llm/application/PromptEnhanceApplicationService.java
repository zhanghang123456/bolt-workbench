package com.bolt.workbench.backend.modules.llm.application;

import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import java.util.Map;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * 为新 `/api/prompt/enhance` 路径提供 config-only raw chunk stream，同时保留主备回退策略。
 */
@Service
@RequiredArgsConstructor(onConstructor_ = @Autowired)
public class PromptEnhanceApplicationService {

    private final ConfigOnlyModelBridgeFactory configOnlyModelBridgeFactory;
    private final LlmCallApplicationService llmCallApplicationService;
    private final PromptTemplateApplicationService promptTemplateApplicationService;
    private final ProviderTaskFallbackService providerTaskFallbackService;

    /**
     * 新增强链路固定输出原始文本 chunk；主备均失败时回退原始 prompt，避免输入框被清空。
     */
    public Flux<String> enhance(PromptEnhanceCommand command) {
        PreparedPromptEnhance prepared;
        try {
            prepared = prepare(command);
        } catch (Throwable primaryError) {
            return fallbackToBackupOrOriginal(command, null, primaryError);
        }
        return llmCallApplicationService.streamPreparedExecution(prepared.getPreparedExecution(), null)
                .doOnComplete(() -> recordOutcome(
                        command,
                        prepared,
                        null,
                        ProviderTaskFallbackOutcome.PRIMARY_SUCCEEDED,
                        null,
                        "primary-succeeded"))
                .onErrorResume(primaryError -> fallbackToBackupOrOriginal(command, prepared, primaryError));
    }

    /**
     * 沿用 enhancer 模板与共享 streaming executor，只把 runtime 解析收紧为 config-only。
     */
    public PreparedPromptEnhance prepare(PromptEnhanceCommand command) {
        PromptEnhanceCommand safeCommand = requireNonNull(command, "command is required");
        String originalPrompt = requireText(safeCommand.getPrompt(), "prompt is required");
        LlmCallApplicationService.ResolvedModelBridge bridge = configOnlyModelBridgeFactory.create(
                safeCommand.getProviderName(),
                safeCommand.getModel(),
                true,
                ProviderRuntimeUseCase.PROMPT_ENHANCE);
        LlmExecutionOptions options = llmCallApplicationService.resolveFinalOptions(
                bridge.getModelInfo(),
                LlmExecutionOptions.builder().streamOutput(true).build(),
                true);
        String model = requireText(bridge.getModelSelection().getModel(), "model is required");
        String provider = requireText(bridge.getModelSelection().getProvider(), "provider is required");
        String systemPrompt = promptTemplateApplicationService.getEnhancerSystemPrompt();
        String userPrompt = promptTemplateApplicationService.renderEnhancerUserPrompt(model, provider, originalPrompt);
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder()
                .requestContext(safeCommand.getRequestContext())
                .useCase(ProviderRuntimeUseCase.PROMPT_ENHANCE)
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(options)
                .bridge(bridge)
                .build();
        return PreparedPromptEnhance.builder()
                .originalPrompt(originalPrompt)
                .bridge(bridge)
                .preparedExecution(preparedExecution)
                .systemPrompt(systemPrompt)
                .userPrompt(userPrompt)
                .build();
    }

    /**
     * 主模型失败后按既有回退策略尝试备用模型，备用仍失败时只回传原始 prompt。
     */
    private Flux<String> fallbackToBackupOrOriginal(
            PromptEnhanceCommand command,
            PreparedPromptEnhance primaryPrepared,
            Throwable primaryError) {
        ProviderFailureCategory primaryFailure = classify(primaryError);
        ModelSelection backupSelection = resolveBackupSelection(command, primaryPrepared);
        if (backupSelection == null) {
            recordOutcome(
                    command,
                    primaryPrepared,
                    null,
                    ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT,
                    primaryFailure,
                    "backup-not-configured");
            return Flux.just(command.getPrompt());
        }

        PromptEnhanceCommand backupCommand = PromptEnhanceCommand.builder()
                .requestContext(command.getRequestContext())
                .prompt(command.getPrompt())
                .providerName(backupSelection.getProvider())
                .model(backupSelection.getModel())
                .build();
        PreparedPromptEnhance backupPrepared;
        try {
            backupPrepared = prepare(backupCommand);
        } catch (Throwable backupPrepareError) {
            recordOutcome(
                    command,
                    primaryPrepared,
                    backupSelection,
                    ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT,
                    classify(backupPrepareError),
                    "backup-prepare-failed");
            return Flux.just(command.getPrompt());
        }

        return llmCallApplicationService.streamPreparedExecution(backupPrepared.getPreparedExecution(), null)
                .doOnComplete(() -> recordOutcome(
                        command,
                        primaryPrepared,
                        backupSelection,
                        ProviderTaskFallbackOutcome.BACKUP_SUCCEEDED,
                        primaryFailure,
                        "backup-succeeded"))
                .onErrorResume(backupError -> {
                    recordOutcome(
                            command,
                            primaryPrepared,
                            backupSelection,
                            ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT,
                            classify(backupError),
                            "backup-failed");
                    return Flux.just(command.getPrompt());
                });
    }

    /**
     * 仅在运行时 profile 可用时解析备用模型，避免空主桥接触发多余 fallback 分支。
     */
    private ModelSelection resolveBackupSelection(PromptEnhanceCommand command, PreparedPromptEnhance primaryPrepared) {
        ProviderRuntimeProfile runtimeProfile = runtimeProfile(primaryPrepared);
        if (runtimeProfile == null) {
            return null;
        }
        return providerTaskFallbackService.resolveBackupSelection(
                        ProviderRuntimeUseCase.PROMPT_ENHANCE,
                        runtimeProfile,
                        new ModelSelection(runtimeProfile.getProvider(), runtimeProfile.getModel()),
                        command == null ? null : command.getProviderName())
                .orElse(null);
    }

    /**
     * fallback 记录继续只保留 provider/model 安全摘要，不把 prompt 或 credential 写入元数据。
     */
    private void recordOutcome(
            PromptEnhanceCommand command,
            PreparedPromptEnhance primaryPrepared,
            ModelSelection backupSelection,
            ProviderTaskFallbackOutcome outcome,
            ProviderFailureCategory failureCategory,
            String reason) {
        ProviderRuntimeProfile runtimeProfile = runtimeProfile(primaryPrepared);
        if (runtimeProfile == null) {
            return;
        }
        providerTaskFallbackService.recordOutcome(
                command == null ? null : command.getRequestContext(),
                ProviderRuntimeUseCase.PROMPT_ENHANCE,
                runtimeProfile,
                new ModelSelection(runtimeProfile.getProvider(), runtimeProfile.getModel()),
                command == null ? null : command.getProviderName(),
                backupSelection,
                outcome,
                failureCategory,
                reason,
                Map.of("streamOutput", true));
    }

    /**
     * 分类失败原因时复用统一分类器，避免新接口自己定义一套错误标签。
     */
    private ProviderFailureCategory classify(Throwable throwable) {
        return providerTaskFallbackService.classify(throwable);
    }

    /**
     * 主桥接不存在时返回 null，供 fallback 逻辑直接短路。
     */
    private ProviderRuntimeProfile runtimeProfile(PreparedPromptEnhance prepared) {
        return prepared == null || prepared.getBridge() == null ? null : prepared.getBridge().getRuntimeProfile();
    }

    /**
     * 新接口只对外保留 prompt 与流式执行所需的最小预备结果。
     */
    @Value
    @Builder
    public static class PreparedPromptEnhance {
        String originalPrompt;
        String systemPrompt;
        String userPrompt;
        LlmCallApplicationService.ResolvedModelBridge bridge;
        LlmCallApplicationService.PreparedExecution preparedExecution;
    }
}
