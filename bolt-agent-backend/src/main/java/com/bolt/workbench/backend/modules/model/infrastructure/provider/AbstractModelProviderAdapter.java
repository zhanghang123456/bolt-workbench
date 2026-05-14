package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.domain.DynamicModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ProviderCapabilities;
import com.bolt.workbench.backend.modules.model.domain.ProviderInfo;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderRuntimeConfig;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;

public abstract class AbstractModelProviderAdapter implements ModelProvider {

    protected final Logger log = LoggerFactory.getLogger(getClass());
    protected final ObjectMapper objectMapper;
    private final ProviderDescriptor descriptor;
    private final ProviderRuntimeConfig runtimeConfig;
    private final List<ModelInfo> staticModels;
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    protected AbstractModelProviderAdapter(
            ObjectMapper objectMapper,
            ProviderDescriptor descriptor,
            ProviderRuntimeConfig runtimeConfig,
            List<ModelInfo> staticModels) {
        this.objectMapper = objectMapper;
        this.descriptor = descriptor;
        this.runtimeConfig = runtimeConfig;
        this.staticModels = List.copyOf(staticModels);
    }

    @Override
    public String name() {
        return descriptor.getName();
    }

    @Override
    public List<ModelInfo> staticModels() {
        return staticModels;
    }

    @Override
    public ProviderInfo providerInfo() {
        return new ProviderInfo(
                descriptor.getName(),
                staticModels,
                descriptor.getApiKeyLink(),
                descriptor.getLabelForGetApiKey(),
                descriptor.getIcon(),
                descriptor.getDisplayName() == null ? descriptor.getName() : descriptor.getDisplayName(),
                descriptor.getEnabled(),
                descriptor.getImplemented(),
                this instanceof DynamicModelProvider,
                runtimeConfig == null ? null : runtimeConfig.effectiveModelDiscoveryMode(),
                runtimeConfig == null ? null : runtimeConfig.isCredentialOptional(),
                descriptor.getOpenAiCompatible(),
                descriptor.getLocalRuntime());
    }

    @Override
    public ProviderRuntimeConfig runtimeConfig() {
        return runtimeConfig;
    }

    @Override
    public ProviderCapabilities capabilities() {
        return descriptor.getCapabilities();
    }

    protected JsonNode getJson(String url, Map<String, String> headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                .GET()
                .timeout(Duration.ofSeconds(5));
        headers.forEach(builder::header);
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return objectMapper.readTree(response.body());
    }

    protected String resolveBaseUrl(ProviderCredentialContext context) {
        String baseUrl = context != null && context.getBaseUrl() != null && !context.getBaseUrl().isBlank()
                ? context.getBaseUrl()
                : runtimeConfig.getDefaultBaseUrl();
        if (baseUrl == null || baseUrl.isBlank()) {
            return null;
        }
        if (baseUrl.endsWith("/")) {
            return baseUrl.substring(0, baseUrl.length() - 1);
        }
        return baseUrl;
    }

    protected String resolveApiKey(ProviderCredentialContext context) {
        if (context == null || context.getApiKey() == null || context.getApiKey().isBlank()) {
            return null;
        }
        return context.getApiKey();
    }
}
