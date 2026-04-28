package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import lombok.experimental.UtilityClass;

import java.util.Locale;
import java.util.Map;

@UtilityClass
public class ProviderNameAliases {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("anthropic", "Anthropic"),
            Map.entry("google", "Google"),
            Map.entry("ollama", "Ollama"),
            Map.entry("openai", "OpenAI"),
            Map.entry("openrouter", "OpenRouter"),
            Map.entry("open-router", "OpenRouter"),
            Map.entry("openailike", "OpenAILike"),
            Map.entry("openai-like", "OpenAILike"),
            Map.entry("lmstudio", "LMStudio"),
            Map.entry("lm-studio", "LMStudio"));

    public static String canonicalize(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            return null;
        }
        if (ALIASES.containsValue(providerName)) {
            return providerName;
        }
        return ALIASES.getOrDefault(providerName.toLowerCase(Locale.ROOT), providerName);
    }
}
