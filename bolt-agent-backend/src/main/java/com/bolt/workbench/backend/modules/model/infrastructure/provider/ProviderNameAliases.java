package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import lombok.experimental.UtilityClass;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

@UtilityClass
public class ProviderNameAliases {

    private static final Map<String, String> ALIASES = Map.ofEntries(
            Map.entry("amazonbedrock", "AmazonBedrock"),
            Map.entry("amazon-bedrock", "AmazonBedrock"),
            Map.entry("anthropic", "Anthropic"),
            Map.entry("cerebras", "Cerebras"),
            Map.entry("cohere", "Cohere"),
            Map.entry("deepseek", "Deepseek"),
            Map.entry("deep-seek", "Deepseek"),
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
            Map.entry("zai", "Z.ai"),
            Map.entry("z-ai", "Z.ai"),
            Map.entry("z.ai", "Z.ai"),
            Map.entry("lmstudio", "LMStudio"),
            Map.entry("lm-studio", "LMStudio"));

    /**
     * 将 provider 名规范到兼容契约中的 legacy 名称，避免内部别名破坏旧 Cookie 与请求体查询。
     */
    public static String canonicalize(String providerName) {
        if (providerName == null || providerName.isBlank()) {
            return null;
        }
        if (ALIASES.containsValue(providerName)) {
            return providerName;
        }
        return ALIASES.getOrDefault(providerName.toLowerCase(Locale.ROOT), providerName);
    }

    /**
     * 生成按优先级排序的候选名称，便于仓储查询兼容历史写入值与当前规范名。
     */
    public static Set<String> candidateNames(String providerName) {
        LinkedHashSet<String> candidates = new LinkedHashSet<>();
        if (providerName == null || providerName.isBlank()) {
            return candidates;
        }
        candidates.add(providerName);
        candidates.add(canonicalize(providerName));
        return candidates;
    }
}
