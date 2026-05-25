package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelProviderRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Configuration
public class ProviderRegistryConfiguration {

    private static final Map<String, Integer> REGISTRATION_ORDER = Map.of(
            "Anthropic", 0,
            "Google", 1,
            "Deepseek", 2,
            "Ollama", 3,
            "OpenAI", 4,
            "OpenRouter", 5,
            "OpenAILike", 6,
            "LMStudio", 7);

    /**
     * provider 注册按旧前端顺序稳定输出，未知 provider 追加在末尾。
     */
    @Bean
    public ModelProviderRegistry modelProviderRegistry(List<ModelProvider> providers) {
        List<ModelProvider> ordered = providers.stream()
                .sorted(Comparator.comparingInt(provider -> REGISTRATION_ORDER.getOrDefault(provider.name(), Integer.MAX_VALUE)))
                .toList();
        return new StaticProviderRegistry(ordered);
    }
}
