package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import com.bolt.workbench.backend.modules.model.application.fallback.ProviderTaskFallbackService;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import java.util.Map;
import lombok.Builder;
import lombok.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

/**
 * 负责把 enhancer 模板、桥接结果与流式 executor 串联成 raw token 流。
 */
@Service
public class EnhancePromptApplicationService {

    private final LlmCallApplicationService llmCallApplicationService;
    private final PromptTemplateApplicationService promptTemplateApplicationService;
    private final LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor;
    private final LowRiskPromptAdapter lowRiskPromptAdapter;
    private final ProviderTaskFallbackService providerTaskFallbackService;

    @Autowired
    public EnhancePromptApplicationService(
            LlmCallApplicationService llmCallApplicationService,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor,
            LowRiskPromptAdapter lowRiskPromptAdapter,
            ProviderTaskFallbackService providerTaskFallbackService) {
        this.llmCallApplicationService = llmCallApplicationService;
        this.promptTemplateApplicationService = promptTemplateApplicationService;
        this.langChain4jStreamingLlmExecutor = langChain4jStreamingLlmExecutor;
        this.lowRiskPromptAdapter = lowRiskPromptAdapter;
        this.providerTaskFallbackService = providerTaskFallbackService;
    }

    public EnhancePromptApplicationService(
            LlmCallApplicationService llmCallApplicationService,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor) {
        this(llmCallApplicationService, promptTemplateApplicationService, langChain4jStreamingLlmExecutor, null, null);
    }

    /**
     * 增强接口固定走流式执行；主备均失败时按兼容契约返回原始 prompt。
     */
    public Flux<String> enhance(PromptEnhancementCommand command) {
        PreparedPromptEnhancement prepared;
        try {
            prepared = prepareEnhancement(command);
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
     * 先复用共享 bridge，再按 Prompt 模板渲染 enhancer system/user prompt。
     */
    public PreparedPromptEnhancement prepareEnhancement(PromptEnhancementCommand command) {
        PromptEnhancementCommand safeCommand = requireNonNull(command, "command is required");
        String originalPrompt = requireText(safeCommand.getOriginalPrompt(), "originalPrompt is required");
        LlmCallApplicationService.ResolvedModelBridge bridge = llmCallApplicationService.resolveBridge(
                safeCommand.getRequestContext(),
                safeCommand.getModelSelection(),
                safeCommand.getProviderName(),
                safeCommand.getRequestBodyApiKeys(),
                safeCommand.getProviderConfig(),
                true,
                ProviderRuntimeUseCase.PROMPT_ENHANCE);
        LlmExecutionOptions options = llmCallApplicationService.resolveFinalOptions(bridge.getModelInfo(), safeCommand.getOptions(), true);
        ModelSelection bridgeSelection = requireNonNull(bridge.getModelSelection(), "resolved model selection is required");
        String model = requireText(bridgeSelection.getModel(), "model is required");
        String provider = requireText(bridgeSelection.getProvider(), "provider is required");
        Map<String, Object> variables = details(
                "model", model,
                "provider", provider,
                "message", originalPrompt);
        String systemPrompt = requireText(
                renderEnhancerSystemPrompt(safeCommand, bridge),
                "systemPrompt must not be empty");
        String userPrompt = renderEnhancerPrompt(safeCommand, bridge, variables);
        requireText(userPrompt, "userPrompt must not be empty");
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder()
                .requestContext(safeCommand.getRequestContext())
                .useCase(ProviderRuntimeUseCase.PROMPT_ENHANCE)
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(options)
                .bridge(bridge)
                .build();

        return PreparedPromptEnhancement.builder()
                .originalPrompt(originalPrompt)
                .systemPrompt(systemPrompt)
                .userPrompt(userPrompt)
                .options(options)
                .bridge(bridge)
                .preparedExecution(preparedExecution)
                .build();
    }

    /**
     * Enhancer system prompt 也通过 registry 渲染；老构造器场景保留服务端 fallback。
     */
    private String renderEnhancerSystemPrompt(
            PromptEnhancementCommand command,
            LlmCallApplicationService.ResolvedModelBridge bridge) {
        if (lowRiskPromptAdapter == null) {
            return legacyEnhancerSystemPrompt();
        }
        return lowRiskPromptAdapter.render(
                PromptTemplates.ENHANCER_SYSTEM_ID,
                PromptTemplateType.SYSTEM,
                buildPromptContext(command, bridge, "enhancer"),
                Map.of(),
                this::legacyEnhancerSystemPrompt).getContent();
    }

    /**
     * Enhancer user prompt 使用 prompt-enhancer 模板，确保 DB 版本和 snapshot 可追踪。
     */
    private String renderEnhancerPrompt(
            PromptEnhancementCommand command,
            LlmCallApplicationService.ResolvedModelBridge bridge,
            Map<String, Object> variables) {
        if (lowRiskPromptAdapter == null) {
            return legacyEnhancerUserPrompt(variables);
        }
        return lowRiskPromptAdapter.render(
                PromptTemplates.PROMPT_ENHANCER_ID,
                PromptTemplateType.PROMPT_ENHANCER,
                buildPromptContext(command, bridge, "enhancer"),
                variables,
                () -> legacyEnhancerUserPrompt(variables)).getContent();
    }

    /**
     * 统一构造 enhancer resolution 上下文，避免 system/user 两条链路维度不一致。
     */
    private PromptRenderContext buildPromptContext(
            PromptEnhancementCommand command,
            LlmCallApplicationService.ResolvedModelBridge bridge,
            String chatMode) {
        return PromptRenderContext.builder()
                .traceId(command.getRequestContext() == null ? null : command.getRequestContext().getTraceId())
                .runId(command.getRequestContext() == null ? null : command.getRequestContext().getRequestId())
                .conversationId(command.getRequestContext() == null ? null : command.getRequestContext().getConversationId())
                .provider(bridge.getModelSelection().getProvider())
                .model(bridge.getModelSelection().getModel())
                .chatMode(chatMode)
                .environment("default")
                .build();
    }

    /**
     * 服务端 fallback system prompt 来自内置模板，不依赖前端文件。
     */
    private String legacyEnhancerSystemPrompt() {
        return promptTemplateApplicationService.render(PromptTemplates.ENHANCER_SYSTEM_ID, Map.of());
    }

    /**
     * 服务端 fallback user prompt 保留旧模板渲染行为，供 adapter 异常时使用。
     */
    private String legacyEnhancerUserPrompt(Map<String, Object> variables) {
        return promptTemplateApplicationService.render(PromptTemplates.ENHANCER_USER_ID, variables);
    }

    /**
     * 主模型失败后尝试备用模型，备用仍失败则只返回原始 prompt。
     */
    private Flux<String> fallbackToBackupOrOriginal(
            PromptEnhancementCommand command,
            PreparedPromptEnhancement primaryPrepared,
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
            return Flux.just(command.getOriginalPrompt());
        }

        PromptEnhancementCommand backupCommand = copyForBackup(command, backupSelection);
        PreparedPromptEnhancement backupPrepared;
        try {
            backupPrepared = prepareEnhancement(backupCommand);
        } catch (Throwable backupPrepareError) {
            recordOutcome(
                    command,
                    primaryPrepared,
                    backupSelection,
                    ProviderTaskFallbackOutcome.RETURNED_ORIGINAL_PROMPT,
                    classify(backupPrepareError),
                    "backup-prepare-failed");
            return Flux.just(command.getOriginalPrompt());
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
                    return Flux.just(command.getOriginalPrompt());
                });
    }

    private ModelSelection resolveBackupSelection(PromptEnhancementCommand command, PreparedPromptEnhancement primaryPrepared) {
        if (providerTaskFallbackService == null) {
            return null;
        }
        return providerTaskFallbackService.resolveBackupSelection(
                        ProviderRuntimeUseCase.PROMPT_ENHANCE,
                        runtimeProfile(primaryPrepared),
                        command == null ? null : command.getModelSelection(),
                        command == null ? null : command.getProviderName())
                .orElse(null);
    }

    private PromptEnhancementCommand copyForBackup(PromptEnhancementCommand command, ModelSelection backupSelection) {
        return PromptEnhancementCommand.builder()
                .requestContext(command.getRequestContext())
                .modelSelection(backupSelection)
                .providerName(backupSelection.getProvider())
                .originalPrompt(command.getOriginalPrompt())
                .options(command.getOptions())
                .requestBodyApiKeys(command.getRequestBodyApiKeys())
                .providerConfig(command.getProviderConfig())
                .build();
    }

    private void recordOutcome(
            PromptEnhancementCommand command,
            PreparedPromptEnhancement primaryPrepared,
            ModelSelection backupSelection,
            ProviderTaskFallbackOutcome outcome,
            ProviderFailureCategory failureCategory,
            String reason) {
        if (providerTaskFallbackService == null) {
            return;
        }
        providerTaskFallbackService.recordOutcome(
                command == null ? null : command.getRequestContext(),
                ProviderRuntimeUseCase.PROMPT_ENHANCE,
                runtimeProfile(primaryPrepared),
                command == null ? null : command.getModelSelection(),
                command == null ? null : command.getProviderName(),
                backupSelection,
                outcome,
                failureCategory,
                reason,
                Map.of("streamOutput", true));
    }

    private ProviderRuntimeProfile runtimeProfile(PreparedPromptEnhancement prepared) {
        return prepared == null || prepared.getBridge() == null ? null : prepared.getBridge().getRuntimeProfile();
    }

    private ProviderFailureCategory classify(Throwable throwable) {
        return providerTaskFallbackService == null ? ProviderFailureCategory.UNKNOWN : providerTaskFallbackService.classify(throwable);
    }

    @Value
    @Builder
    public static class PreparedPromptEnhancement {
        String originalPrompt;
        String systemPrompt;
        String userPrompt;
        LlmExecutionOptions options;
        LlmCallApplicationService.ResolvedModelBridge bridge;
        LlmCallApplicationService.PreparedExecution preparedExecution;
    }
}
