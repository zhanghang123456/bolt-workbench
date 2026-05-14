package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
public class OpenRouterProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private static final List<ModelInfo> STATIC_MODELS = List.of(
            new ModelInfo("anthropic/claude-3.5-sonnet", "Claude 3.5 Sonnet", "OpenRouter", 200000, null),
            new ModelInfo("openai/gpt-4o", "GPT-4o", "OpenRouter", 128000, null));

    public OpenRouterProviderAdapter(ObjectMapper objectMapper) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("OpenRouter")
                        .apiKeyLink("https://openrouter.ai/settings/keys")
                        .capabilities(new ProviderCapabilities(true, true, true, true, false, true))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://openrouter.ai/api/v1")
                        .apiTokenEnvKey("OPEN_ROUTER_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .publicModelDiscovery(true)
                        .modelDiscoveryMode(com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode.PUBLIC)
                        .build(),
                STATIC_MODELS);
    }

    @Override
    public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
        String baseUrl = resolveBaseUrl(context);
        String apiKey = resolveApiKey(context);
        try {
            Map<String, String> headers = new java.util.LinkedHashMap<>();
            headers.put("Content-Type", "application/json");
            if (apiKey != null && !apiKey.isBlank()) {
                headers.put("Authorization", "Bearer " + apiKey);
            }
            JsonNode root = getJson(baseUrl + "/models", headers);
            List<ModelInfo> items = new java.util.ArrayList<>();
            for (JsonNode node : root.path("data")) {
                String id = node.path("id").asText(null);
                String nameLabel = node.path("name").asText(id);
                int contextWindow = Math.min(node.path("context_length").asInt(32000), 1_000_000);
                double promptPrice = node.path("pricing").path("prompt").asDouble(0D) * 1_000_000D;
                double completionPrice = node.path("pricing").path("completion").asDouble(0D) * 1_000_000D;
                String contextLabel = contextWindow >= 1_000_000
                        ? (contextWindow / 1_000_000) + "M"
                        : (contextWindow / 1000) + "k";
                items.add(new ModelInfo(
                        id,
                        nameLabel + " - in:$" + String.format("%.2f", promptPrice)
                                + " out:$" + String.format("%.2f", completionPrice)
                                + " - context " + contextLabel,
                        name(),
                        contextWindow,
                        null));
            }
            return items.stream()
                    .sorted(java.util.Comparator.comparing(ModelInfo::getLabel))
                    .toList();
        } catch (Exception exception) {
            log.warn("Failed to fetch OpenRouter dynamic models", exception);
            return List.of();
        }
    }
}
