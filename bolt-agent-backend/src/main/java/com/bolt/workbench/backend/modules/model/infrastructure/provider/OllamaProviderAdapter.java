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
public class OllamaProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private final LocalRuntimeUrlResolver localRuntimeUrlResolver;

    public OllamaProviderAdapter(ObjectMapper objectMapper, LocalRuntimeUrlResolver localRuntimeUrlResolver) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("Ollama")
                        .localRuntime(true)
                        .apiKeyLink("https://ollama.com/download")
                        .labelForGetApiKey("Download Ollama")
                        .icon("i-ph:cloud-arrow-down")
                        .capabilities(new ProviderCapabilities(true, true, false, true, true, false))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .baseUrlEnvKey("OLLAMA_API_BASE_URL")
                        .supportsCustomBaseUrl(true)
                        .credentialOptional(true)
                        .publicModelDiscovery(true)
                        .modelDiscoveryMode(com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode.LOCAL)
                        .build(),
                List.of());
        this.localRuntimeUrlResolver = localRuntimeUrlResolver;
    }

    @Override
    public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
        String baseUrl = localRuntimeUrlResolver.resolve(resolveBaseUrl(context));
        if (baseUrl == null) {
            return List.of();
        }
        try {
            JsonNode root = getJson(baseUrl + "/api/tags", Map.of());
            List<ModelInfo> items = new java.util.ArrayList<>();
            for (JsonNode node : root.path("models")) {
                String modelName = node.path("name").asText(null);
                if (modelName == null) {
                    continue;
                }
                String parameterSize = node.path("details").path("parameter_size").asText("");
                items.add(new ModelInfo(
                        modelName,
                        parameterSize.isBlank() ? modelName : modelName + " (" + parameterSize + ")",
                        name(),
                        8000,
                        null));
            }
            return items;
        } catch (Exception exception) {
            log.warn("Failed to fetch Ollama dynamic models", exception);
            return List.of();
        }
    }
}
