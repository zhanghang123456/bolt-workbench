package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptRendererType;
import java.util.Map;
import lombok.Builder;

/**
 * Prompt render 输入命令，承接 resolution result 与变量上下文。
 */
@Builder
public record PromptRenderCommand(
        PromptResolutionResult resolution,
        Map<String, Object> variables,
        PromptRendererType rendererType
) {

    public Map<String, Object> variables() {
        return variables == null ? Map.of() : Map.copyOf(variables);
    }
}
