package com.bolt.workbench.backend.modules.llm.application.prompt;

import com.bolt.workbench.backend.modules.llm.domain.PromptBinding;
import com.bolt.workbench.backend.modules.llm.domain.PromptBindingStatus;
import java.util.Locale;
import org.springframework.util.StringUtils;

/**
 * 匹配 binding 的请求维度，不在业务 Service 中硬编码 provider/model 判断。
 */
public class PromptBindingMatcher {

    public boolean matches(PromptBinding binding, PromptResolutionCommand command) {
        if (binding == null || binding.getStatus() != PromptBindingStatus.ENABLED) {
            return false;
        }
        return matchesExactOrBlank(binding.getChatMode(), command.chatMode())
                && matchesPatternOrBlank(binding.getProviderPattern(), command.provider())
                && matchesPatternOrBlank(binding.getModelPattern(), command.model())
                && matchesExactOrBlank(binding.getLocale(), command.locale())
                && matchesExactOrBlank(binding.getEnvironment(), command.environment())
                && featureFlagSatisfied(binding, command);
    }

    private boolean featureFlagSatisfied(PromptBinding binding, PromptResolutionCommand command) {
        if (!StringUtils.hasText(binding.getFeatureFlag())) {
            return true;
        }
        return command.featureFlags().contains(binding.getFeatureFlag());
    }

    private boolean matchesExactOrBlank(String expected, String actual) {
        if (!StringUtils.hasText(expected)) {
            return true;
        }
        return StringUtils.hasText(actual) && expected.equalsIgnoreCase(actual);
    }

    private boolean matchesPatternOrBlank(String pattern, String actual) {
        if (!StringUtils.hasText(pattern)) {
            return true;
        }
        if (!StringUtils.hasText(actual)) {
            return false;
        }
        String normalizedPattern = pattern.toLowerCase(Locale.ROOT).trim();
        String normalizedActual = actual.toLowerCase(Locale.ROOT).trim();
        if ("*".equals(normalizedPattern)) {
            return true;
        }
        if (normalizedPattern.contains("*")) {
            String regex = normalizedPattern.replace(".", "\\.").replace("*", ".*");
            return normalizedActual.matches(regex);
        }
        return normalizedPattern.equals(normalizedActual);
    }
}
