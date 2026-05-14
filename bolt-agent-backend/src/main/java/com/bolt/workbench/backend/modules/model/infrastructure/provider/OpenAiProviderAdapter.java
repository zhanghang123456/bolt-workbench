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
public class OpenAiProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private static final List<ModelInfo> STATIC_MODELS = List.of(
            new ModelInfo("gpt-4o", "GPT-4o", "OpenAI", 128000, 4096),
            new ModelInfo("gpt-4o-mini", "GPT-4o Mini", "OpenAI", 128000, 4096),
            new ModelInfo("gpt-3.5-turbo", "GPT-3.5 Turbo", "OpenAI", 16000, 4096),
            new ModelInfo("o1-preview", "o1-preview", "OpenAI", 128000, 32000),
            new ModelInfo("o1-mini", "o1-mini", "OpenAI", 128000, 65000));

    public OpenAiProviderAdapter(ObjectMapper objectMapper) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("OpenAI")
                        .apiKeyLink("https://platform.openai.com/api-keys")
                        .capabilities(new ProviderCapabilities(true, true, true, true, false, true))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://api.openai.com/v1")
                        .apiTokenEnvKey("OPENAI_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .modelDiscoveryMode(com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode.CREDENTIAL_REQUIRED)
                        .build(),
                STATIC_MODELS);
    }

    @Override
    public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
        String apiKey = resolveApiKey(context);
        if (apiKey == null) {
            log.info("OpenAI dynamic model fetch skipped because api key is missing");
            return List.of();
        }
        String baseUrl = resolveBaseUrl(context);
        try {
            JsonNode root = getJson(baseUrl + "/models", Map.of("Authorization", "Bearer " + apiKey));
            Set<String> staticIds = STATIC_MODELS.stream().map(ModelInfo::getName).collect(java.util.stream.Collectors.toSet());
            List<ModelInfo> items = new java.util.ArrayList<>();
            int totalModelsSeen = 0;
            int filteredAsChatFamily = 0;
            for (JsonNode node : root.path("data")) {
                totalModelsSeen++;
                String id = node.path("id").asText(null);
                String object = node.path("object").asText(null);
                if (!"model".equals(object) || id == null || staticIds.contains(id)) {
                    continue;
                }
                if (!(id.startsWith("gpt-") || id.startsWith("o") || id.startsWith("chatgpt-"))) {
                    continue;
                }
                filteredAsChatFamily++;
                int contextWindow = node.hasNonNull("context_length") ? node.get("context_length").asInt() : inferContextWindow(id);
                int maxCompletionTokens = inferCompletionTokens(id);
                items.add(new ModelInfo(
                        id,
                        id + " (" + Math.max(1, contextWindow / 1000) + "k context)",
                        name(),
                        Math.min(contextWindow, 128000),
                        maxCompletionTokens));
            }
            log.info(
                    "OpenAI dynamic model fetch completed totalSeen={} accepted={} staticFallbacks={}",
                    totalModelsSeen,
                    filteredAsChatFamily,
                    STATIC_MODELS.size());
            return items;
        } catch (Exception exception) {
            log.warn("Failed to fetch OpenAI dynamic models", exception);
            return List.of();
        }
    }

    private int inferContextWindow(String id) {
        if (id.contains("gpt-4o")) {
            return 128000;
        }
        if (id.contains("gpt-4-turbo") || id.contains("gpt-4-1106")) {
            return 128000;
        }
        if (id.contains("gpt-4")) {
            return 8192;
        }
        if (id.contains("gpt-3.5-turbo")) {
            return 16385;
        }
        return 32000;
    }

    private int inferCompletionTokens(String id) {
        if (id.startsWith("o1-preview")) {
            return 32000;
        }
        if (id.startsWith("o1-mini")) {
            return 65000;
        }
        if (id.startsWith("o1")) {
            return 32000;
        }
        if (id.contains("o3") || id.contains("o4")) {
            return 100000;
        }
        if (id.contains("gpt-4")) {
            return 8192;
        }
        return 4096;
    }
}
