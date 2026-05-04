package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import lombok.experimental.UtilityClass;

import java.util.Locale;
import java.util.Map;

@UtilityClass
public class ProviderNameAliases {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("amazonbedrock", "AmazonBedrock"),
            Map.entry("amazon-bedrock", "AmazonBedrock"),
            Map.entry("anthropic", "Anthropic"),
            Map.entry("cerebras", "Cerebras"),
            Map.entry("cohere", "Cohere"),
            Map.entry("deepseek", "DeepSeek"),
            Map.entry("deep-seek", "DeepSeek"),
            Map.entry("fireworks", "Fireworks"),
            Map.entry("github", "Github"),
            Map.entry("google", "Google"),
            Map.entry("groq", "Groq"),
            Map.entry("huggingface", "HuggingFace"),
            Map.entry("hugging-face", "HuggingFace"),
            Map.entry("hyperbolic", "Hyperbolic"),
            Map.entry("ollama", "Ollama"),
            Map.entry("openai", "OpenAI"),
            Map.entry("open_ai", "OpenAI"),
            Map.entry("openrouter", "OpenRouter"),
            Map.entry("open-router", "OpenRouter"),
            Map.entry("openailike", "OpenAILike"),
            Map.entry("openai-like", "OpenAILike"),
            Map.entry("perplexity", "Perplexity"),
            Map.entry("together", "Together"),
            Map.entry("xai", "xAI"),
            Map.entry("x-ai", "xAI"),
            Map.entry("moonshot", "Moonshot"),
            Map.entry("zai", "ZAI"),
            Map.entry("z-ai", "ZAI"),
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
