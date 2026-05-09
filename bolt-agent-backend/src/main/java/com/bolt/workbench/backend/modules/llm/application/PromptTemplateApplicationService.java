package com.bolt.workbench.backend.modules.llm.application;

import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateId;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateRepository;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplateRenderer;
import com.bolt.workbench.backend.modules.llm.infrastructure.prompt.PromptTemplates;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

/**
 * 统一提供 Prompt 模板查询与渲染，避免调用方散落拼接逻辑。
 */
@Service
@RequiredArgsConstructor
public class PromptTemplateApplicationService {

    private final PromptTemplateRepository promptTemplateRepository;
    private final PromptTemplateRenderer promptTemplateRenderer;

    public PromptTemplate getRequired(PromptTemplateId id) {
        return promptTemplateRepository.getRequired(id);
    }

    /**
     * 对外暴露模板渲染入口，复用仓储与严格变量校验规则。
     */
    public String render(PromptTemplateId id, Map<String, Object> variables) {
        return promptTemplateRenderer.render(getRequired(id), variables);
    }

    public String getEnhancerSystemPrompt() {
        return getRequired(PromptTemplates.ENHANCER_SYSTEM_ID).getContent();
    }

    public String renderEnhancerUserPrompt(String model, String provider, String message) {
        return render(PromptTemplates.ENHANCER_USER_ID, details(
                "model", requireText(model, "model is required"),
                "provider", requireText(provider, "provider is required"),
                "message", requireText(message, "message is required")));
    }
}
