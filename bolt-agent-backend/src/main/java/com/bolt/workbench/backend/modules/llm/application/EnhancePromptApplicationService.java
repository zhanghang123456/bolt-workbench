package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.Map;
import lombok.Builder;
import lombok.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

/**
 * 负责把 enhancer 模板、桥接结果与流式 executor 串联成 raw token 流。
 */
@Service
public class EnhancePromptApplicationService {

    private final LlmCallApplicationService llmCallApplicationService;
    private final PromptTemplateApplicationService promptTemplateApplicationService;
    private final LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor;
    private final LowRiskPromptAdapter lowRiskPromptAdapter;

    @Autowired
    public EnhancePromptApplicationService(
            LlmCallApplicationService llmCallApplicationService,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor,
            LowRiskPromptAdapter lowRiskPromptAdapter) {
        this.llmCallApplicationService = llmCallApplicationService;
        this.promptTemplateApplicationService = promptTemplateApplicationService;
        this.langChain4jStreamingLlmExecutor = langChain4jStreamingLlmExecutor;
        this.lowRiskPromptAdapter = lowRiskPromptAdapter;
    }

    public EnhancePromptApplicationService(
            LlmCallApplicationService llmCallApplicationService,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor) {
        this(llmCallApplicationService, promptTemplateApplicationService, langChain4jStreamingLlmExecutor, null);
    }

    /**
     * 增强接口固定走流式执行，输出直接透传 executor 的原始 token。
     */
    public Flux<String> enhance(PromptEnhancementCommand command) {
        return langChain4jStreamingLlmExecutor.execute(prepareEnhancement(command).getPreparedExecution());
    }

    /**
     * 先复用共享 bridge，再按 Prompt 模板渲染 enhancer system/user prompt。
     */
    public PreparedPromptEnhancement prepareEnhancement(PromptEnhancementCommand command) {
        PromptEnhancementCommand safeCommand = requireCommand(command);
        if (safeCommand.getOriginalPrompt() == null || safeCommand.getOriginalPrompt().isBlank()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "originalPrompt is required");
        }
        LlmCallApplicationService.ResolvedModelBridge bridge = llmCallApplicationService.resolveBridge(
                safeCommand.getRequestContext(),
                safeCommand.getModelSelection(),
                safeCommand.getProviderName(),
                safeCommand.getRequestBodyApiKeys(),
                safeCommand.getProviderConfig(),
                true);
        LlmExecutionOptions options = llmCallApplicationService.resolveFinalOptions(bridge.getModelInfo(), safeCommand.getOptions(), true);
        String systemPrompt = promptTemplateApplicationService.render(PromptTemplates.ENHANCER_SYSTEM_ID, Map.of());
        requirePromptText(systemPrompt, "systemPrompt");
        ModelSelection bridgeSelection = bridge.getModelSelection();
        if (bridgeSelection == null || bridgeSelection.getModel() == null || bridgeSelection.getModel().isBlank()
                || bridgeSelection.getProvider() == null || bridgeSelection.getProvider().isBlank()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "resolved model selection is required");
        }
        Map<String, Object> variables = Map.of(
                "model", bridgeSelection.getModel(),
                "provider", bridgeSelection.getProvider(),
                "message", safeCommand.getOriginalPrompt());
        String userPrompt = renderEnhancerPrompt(safeCommand, bridge, variables);
        requirePromptText(userPrompt, "userPrompt");
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder()
                .prompt(LlmPrompt.singleUserMessage(systemPrompt, userPrompt))
                .options(options)
                .bridge(bridge)
                .build();

        return PreparedPromptEnhancement.builder()
                .originalPrompt(safeCommand.getOriginalPrompt())
                .systemPrompt(systemPrompt)
                .userPrompt(userPrompt)
                .options(options)
                .bridge(bridge)
                .preparedExecution(preparedExecution)
                .build();
    }

    private String renderEnhancerPrompt(
            PromptEnhancementCommand command,
            LlmCallApplicationService.ResolvedModelBridge bridge,
            Map<String, Object> variables) {
        if (lowRiskPromptAdapter == null) {
            return legacyEnhancerUserPrompt(variables);
        }
        PromptRenderContext context = PromptRenderContext.builder()
                .traceId(command.getRequestContext() == null ? null : command.getRequestContext().getTraceId())
                .runId(command.getRequestContext() == null ? null : command.getRequestContext().getRequestId())
                .conversationId(command.getRequestContext() == null ? null : command.getRequestContext().getConversationId())
                .provider(bridge.getModelSelection().getProvider())
                .model(bridge.getModelSelection().getModel())
                .chatMode("enhancer")
                .environment("default")
                .build();
        return lowRiskPromptAdapter.render(
                PromptTemplates.PROMPT_ENHANCER_ID,
                PromptTemplateType.PROMPT_ENHANCER,
                context,
                variables,
                () -> legacyEnhancerUserPrompt(variables)).getContent();
    }

    private String legacyEnhancerUserPrompt(Map<String, Object> variables) {
        return promptTemplateApplicationService.render(PromptTemplates.ENHANCER_USER_ID, variables);
    }

    /**
     * 统一对外部输入做空值保护，避免下游出现难定位的 NPE。
     */
    private PromptEnhancementCommand requireCommand(PromptEnhancementCommand command) {
        if (command == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "command is required");
        }
        return command;
    }

    private void requirePromptText(String prompt, String fieldName) {
        if (prompt == null || prompt.isBlank()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, fieldName + " must not be empty");
        }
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
