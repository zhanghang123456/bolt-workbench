package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
public class OpenAiCompatibleProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private final Environment environment;

    public OpenAiCompatibleProviderAdapter(ObjectMapper objectMapper, Environment environment) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("OpenAILike")
                        .openAiCompatible(true)
                        .capabilities(new ProviderCapabilities(true, true, true, true, false, true))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .baseUrlEnvKey("OPENAI_LIKE_API_BASE_URL")
                        .apiTokenEnvKey("OPENAI_LIKE_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .modelDiscoveryMode(com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode.CREDENTIAL_REQUIRED)
                        .build(),
                List.of());
        this.environment = environment;
    }

    @Override
    public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
        String baseUrl = resolveBaseUrl(context);
        String apiKey = resolveApiKey(context);
        if (baseUrl == null || apiKey == null) {
            return parseFallbackModels(context);
        }
        try {
            JsonNode root = getJson(baseUrl + "/models", Map.of("Authorization", "Bearer " + apiKey));
            List<ModelInfo> items = new ArrayList<>();
            for (JsonNode node : root.path("data")) {
                String modelName = node.path("id").asText(null);
                if (modelName != null) {
                    items.add(new ModelInfo(modelName, modelName, name(), 8000, null));
                }
            }
            return items;
        } catch (Exception exception) {
            log.info("OpenAILike /models unavailable, falling back to OPENAI_LIKE_API_MODELS", exception);
            return parseFallbackModels(context);
        }
    }

    private List<ModelInfo> parseFallbackModels(ProviderCredentialContext context) {
        Object fromSettings = context == null || context.getRawSettings() == null
                ? null
                : context.getRawSettings().get("openAiLikeApiModels");
        String modelsEnv = fromSettings == null ? environment.getProperty("OPENAI_LIKE_API_MODELS") : String.valueOf(fromSettings);
        if (modelsEnv == null || modelsEnv.isBlank()) {
            return List.of();
        }
        List<ModelInfo> items = new ArrayList<>();
        for (String entry : modelsEnv.split(";")) {
            String trimmed = entry.trim();
            if (trimmed.isBlank()) {
                continue;
            }
            String[] parts = trimmed.split(":");
            String modelName = parts[0].trim();
            int limit = parts.length > 1 ? Integer.parseInt(parts[1].trim()) : 8000;
            items.add(new ModelInfo(
                    modelName,
                    generateLabel(modelName),
                    name(),
                    limit,
                    null));
        }
        return items;
    }

    private String generateLabel(String modelPath) {
        String[] parts = modelPath.split("/");
        String lastPart = parts[parts.length - 1];
        String normalized = lastPart
                .replaceFirst("^accounts/", "")
                .replaceFirst("^fireworks/models/", "")
                .replaceFirst("^models/", "")
                .replace(' ', '-');
        String[] words = normalized.split("-");
        StringBuilder labelBuilder = new StringBuilder();
        for (int index = 0; index < words.length; index++) {
            String word = words[index];
            if (word.isBlank()) {
                continue;
            }
            if (labelBuilder.length() > 0) {
                labelBuilder.append('-');
            }
            labelBuilder.append(Character.toUpperCase(word.charAt(0)));
            if (word.length() > 1) {
                labelBuilder.append(word.substring(1));
            }
        }
        String label = labelBuilder.toString();
        if (!label.contains("Fireworks") && !label.contains("OpenAI")) {
            label += " (OpenAI Compatible)";
        }
        return label;
    }
}
