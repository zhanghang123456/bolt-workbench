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
import java.util.Set;

@Component
public class AnthropicProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private static final List<ModelInfo> STATIC_MODELS = List.of(
            new ModelInfo("claude-3-5-sonnet-20241022", "Claude 3.5 Sonnet", "Anthropic", 200000, 128000),
            new ModelInfo("claude-3-haiku-20240307", "Claude 3 Haiku", "Anthropic", 200000, 128000),
            new ModelInfo("claude-opus-4-20250514", "Claude 4 Opus", "Anthropic", 200000, 32000));

    public AnthropicProviderAdapter(ObjectMapper objectMapper) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("Anthropic")
                        .apiKeyLink("https://console.anthropic.com/settings/keys")
                        .capabilities(new ProviderCapabilities(true, true, true, true, false, false))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://api.anthropic.com/v1")
                        .apiTokenEnvKey("ANTHROPIC_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .modelDiscoveryMode(com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode.CREDENTIAL_REQUIRED)
                        .build(),
                STATIC_MODELS);
    }

    @Override
    public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
        String apiKey = resolveApiKey(context);
        if (apiKey == null) {
            return List.of();
        }
        String baseUrl = resolveBaseUrl(context);
        try {
            JsonNode root = getJson(baseUrl + "/models", Map.of(
                    "x-api-key", apiKey,
                    "anthropic-version", "2023-06-01"));
            Set<String> staticIds = STATIC_MODELS.stream().map(ModelInfo::getName).collect(java.util.stream.Collectors.toSet());
            List<ModelInfo> items = new java.util.ArrayList<>();
            for (JsonNode node : root.path("data")) {
                String id = node.path("id").asText(null);
                if (id == null || staticIds.contains(id) || !"model".equals(node.path("type").asText())) {
                    continue;
                }
                int contextWindow = node.hasNonNull("max_tokens") ? node.get("max_tokens").asInt() : inferContextWindow(id);
                items.add(new ModelInfo(
                        id,
                        node.path("display_name").asText(id) + " (" + Math.max(1, contextWindow / 1000) + "k context)",
                        name(),
                        contextWindow,
                        inferCompletionTokens(id)));
            }
            return items;
        } catch (Exception exception) {
            log.warn("Failed to fetch Anthropic dynamic models", exception);
            return List.of();
        }
    }

    private int inferContextWindow(String id) {
        if (id.contains("claude")) {
            return 200000;
        }
        return 32000;
    }

    private int inferCompletionTokens(String id) {
        if (id.contains("claude-opus-4")) {
            return 32000;
        }
        if (id.contains("claude-sonnet-4")) {
            return 64000;
        }
        if (id.contains("claude-4")) {
            return 32000;
        }
        return 128000;
    }
}
