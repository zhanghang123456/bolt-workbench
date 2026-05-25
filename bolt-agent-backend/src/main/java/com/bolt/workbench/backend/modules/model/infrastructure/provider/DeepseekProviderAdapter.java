package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * DeepSeek provider 适配器负责注册静态模型、运行时默认值与 OpenAI-compatible 动态模型发现能力。
 */
@Component
public class DeepseekProviderAdapter extends AbstractModelProviderAdapter implements DynamicModelProvider {

    private static final List<ModelInfo> STATIC_MODELS = List.of(
            new ModelInfo("deepseek-v4-flash", "DeepSeek V4 Flash", "Deepseek", 128000, 8192),
            new ModelInfo("deepseek-v4-pro", "DeepSeek V4 Pro", "Deepseek", 128000, 8192),
            new ModelInfo("deepseek-chat", "DeepSeek Chat (compatibility)", "Deepseek", 128000, 8192),
            new ModelInfo("deepseek-reasoner", "DeepSeek Reasoner (compatibility)", "Deepseek", 128000, 8192));

    /**
     * 统一声明 DeepSeek 的默认 endpoint、环境变量名与 provider 能力事实。
     */
    public DeepseekProviderAdapter(ObjectMapper objectMapper) {
        super(
                objectMapper,
                ProviderDescriptor.builder()
                        .name("Deepseek")
                        .displayName("DeepSeek")
                        .apiKeyLink("https://platform.deepseek.com/apiKeys")
                        .openAiCompatible(true)
                        .capabilities(new ProviderCapabilities(true, true, true, true, false, true))
                        .build(),
                ProviderRuntimeConfig.builder()
                        .defaultBaseUrl("https://api.deepseek.com")
                        .apiTokenEnvKey("DEEPSEEK_API_KEY")
                        .supportsCustomBaseUrl(true)
                        .modelDiscoveryMode(com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode.CREDENTIAL_REQUIRED)
                        .build(),
                STATIC_MODELS);
    }

    /**
     * DeepSeek 使用 OpenAI-compatible `/models` 响应，动态模型只补充静态目录外的条目。
     */
    @Override
    public List<ModelInfo> fetchDynamicModels(ProviderCredentialContext context, boolean forceRefresh) {
        String apiKey = resolveApiKey(context);
        if (apiKey == null) {
            log.info("DeepSeek dynamic model fetch skipped because api key is missing");
            return List.of();
        }
        String baseUrl = resolveBaseUrl(context);
        try {
            JsonNode root = getJson(baseUrl + "/models", Map.of("Authorization", "Bearer " + apiKey));
            Set<String> staticIds = STATIC_MODELS.stream()
                    .map(ModelInfo::getName)
                    .collect(java.util.stream.Collectors.toSet());
            List<ModelInfo> items = new ArrayList<>();
            for (JsonNode node : root.path("data")) {
                String id = node.path("id").asText(null);
                String object = node.path("object").asText(null);
                if (id == null || staticIds.contains(id) || (object != null && !"model".equals(object))) {
                    continue;
                }
                items.add(new ModelInfo(id, id + " (Dynamic)", name(), 128000, 8192));
            }
            return items;
        } catch (Exception exception) {
            log.warn("Failed to fetch DeepSeek dynamic models", exception);
            return List.of();
        }
    }
}
