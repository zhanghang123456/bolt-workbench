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
public class GoogleProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private static final List<ModelInfo> STATIC_MODELS = List.of(
            new ModelInfo("gemini-1.5-pro", "Gemini 1.5 Pro", "Google", 2000000, 8192),
            new ModelInfo("gemini-1.5-flash", "Gemini 1.5 Flash", "Google", 1000000, 8192));

    public GoogleProviderAdapter(ObjectMapper objectMapper) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("Google")
                        .apiKeyLink("https://aistudio.google.com/app/apikey")
                        .capabilities(new ProviderCapabilities(true, true, true, true, false, false))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://generativelanguage.googleapis.com/v1beta")
                        .apiTokenEnvKey("GOOGLE_GENERATIVE_AI_API_KEY")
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
            JsonNode root = getJson(baseUrl + "/models?key=" + apiKey, Map.of("Content-Type", "application/json"));
            List<ModelInfo> items = new java.util.ArrayList<>();
            for (JsonNode node : root.path("models")) {
                int outputTokenLimit = node.path("outputTokenLimit").asInt(0);
                String fullName = node.path("name").asText("");
                boolean stable = !fullName.contains("exp") || fullName.contains("flash-exp");
                if (outputTokenLimit <= 8000 || !stable) {
                    continue;
                }
                String modelName = fullName.replace("models/", "");
                int contextWindow = inferContextWindow(modelName, node);
                int finalContext = Math.min(contextWindow, 2_000_000);
                int completionTokens = node.path("outputTokenLimit").asInt(8192);
                String display = node.path("displayName").asText(modelName);
                String contextLabel = finalContext >= 1_000_000
                        ? (finalContext / 1_000_000) + "M"
                        : (finalContext / 1000) + "k";
                items.add(new ModelInfo(
                        modelName,
                        display + " (" + contextLabel + " context)",
                        name(),
                        finalContext,
                        Math.min(completionTokens, 128000)));
            }
            return items;
        } catch (Exception exception) {
            log.warn("Failed to fetch Google dynamic models", exception);
            return List.of();
        }
    }

    private int inferContextWindow(String modelName, JsonNode node) {
        if (node.hasNonNull("inputTokenLimit")) {
            return node.get("inputTokenLimit").asInt();
        }
        if (modelName.contains("gemini-1.5-pro")) {
            return 2_000_000;
        }
        if (modelName.contains("gemini-1.5-flash") || modelName.contains("gemini-2.0-flash")) {
            return 1_000_000;
        }
        return 32000;
    }
}
