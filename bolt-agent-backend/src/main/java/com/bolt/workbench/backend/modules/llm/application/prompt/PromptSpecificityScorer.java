package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import org.springframework.util.StringUtils;

/**
 * 计算 binding 具体程度，用于多规则命中后的稳定排序。
 */
public class PromptSpecificityScorer {

    public int score(PromptBinding binding) {
        int score = 0;
        score += StringUtils.hasText(binding.getChatMode()) ? 1 : 0;
        score += StringUtils.hasText(binding.getProviderPattern()) ? 1 : 0;
        score += StringUtils.hasText(binding.getModelPattern()) ? 1 : 0;
        score += StringUtils.hasText(binding.getLocale()) ? 1 : 0;
        score += StringUtils.hasText(binding.getEnvironment()) ? 1 : 0;
        score += StringUtils.hasText(binding.getFeatureFlag()) ? 1 : 0;
        return score;
    }
}
