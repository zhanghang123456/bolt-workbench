package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.LangChain4jStreamingLlmExecutor;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import lombok.Builder;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.Map;

/**
 * 负责把 enhancer 模板、桥接结果与流式 executor 串联成 raw token 流。
 */
@Service
@RequiredArgsConstructor
public class EnhancePromptApplicationService {

    private final LlmCallApplicationService llmCallApplicationService;
    private final PromptTemplateApplicationService promptTemplateApplicationService;
    private final LangChain4jStreamingLlmExecutor langChain4jStreamingLlmExecutor;

    /**
     * 增强接口固定走流式执行，输出直接透传 executor 的原始 token。
     */
    public Flux<String> enhance(PromptEnhancementCommand command) {
        return langChain4jStreamingLlmExecutor.execute(prepareEnhancement(command).getPreparedExecution());
    }

    /**
     * 先复用共享 bridge，再按 T04 模板渲染 enhancer system/user prompt。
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
        String userPrompt = promptTemplateApplicationService.render(PromptTemplates.ENHANCER_USER_ID, Map.of(
                "model", bridge.getModelSelection().getModel(),
                "provider", bridge.getModelSelection().getProvider(),
                "message", safeCommand.getOriginalPrompt()));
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

    /**
     * 统一对外部输入做空值保护，避免下游出现难定位的 NPE。
     */
    private PromptEnhancementCommand requireCommand(PromptEnhancementCommand command) {
        if (command == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "command is required");
        }
        return command;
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
