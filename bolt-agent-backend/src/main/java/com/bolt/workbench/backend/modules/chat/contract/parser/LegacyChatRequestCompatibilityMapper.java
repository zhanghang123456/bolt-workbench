package com.bolt.workbench.backend.modules.chat.contract.parser;

import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.contract.parser.BoltContractRequestMapper;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 把宽松 `/api/chat` DTO 转为归一化所需的兼容快照，并补齐 cookie provider settings 等外部上下文。
 */
@Component
public class LegacyChatRequestCompatibilityMapper {

    private final ProviderApplicationService providerApplicationService;
    private final BoltContractRequestMapper boltContractRequestMapper;

    public LegacyChatRequestCompatibilityMapper(
            ProviderApplicationService providerApplicationService,
            BoltContractRequestMapper boltContractRequestMapper) {
        this.providerApplicationService = providerApplicationService;
        this.boltContractRequestMapper = boltContractRequestMapper;
    }

    /**
     * 在 API 边界收集 DTO 与真实请求上下文，后续 Normalizer 只消费该快照。
     */
    public ChatRequestCompatibilityInput map(ChatRequestDto request, RequestContext requestContext) {
        ChatRequestDto safeRequest = request == null ? new ChatRequestDto() : request;
        RequestContext effectiveRequestContext = mergeConversationId(requestContext, safeRequest.getConversationId());
        return new ChatRequestCompatibilityInput(
                effectiveRequestContext,
                safeRequest,
                readStructuredProviderName(safeRequest.getProvider()),
                copyProviderSettings(providerApplicationService.resolveProviderSettings(effectiveRequestContext)));
    }

    /**
     * 基于已解析 provider 重新构造 providerConfig，避免把 DTO 原始 provider 对象带进应用层。
     */
    public ProviderConfigRefDto resolveProviderConfig(String providerName) {
        return boltContractRequestMapper.mapProviderConfigRef(providerName);
    }

    /**
     * 为 CompositeCredentialResolver 组装最小请求体，沿用既有 llm 模块的字段形状。
     */
    public Map<String, Object> buildCredentialRequestBody(
            ChatRequestCompatibilityInput input,
            String providerName,
            ProviderConfigRefDto providerConfig) {
        Map<String, Object> requestBody = new LinkedHashMap<>();
        requestBody.put("provider", providerName);
        if (input.request().getModel() != null) {
            requestBody.put("model", input.request().getModel());
        }
        requestBody.put("apiKeys", input.request().getApiKeys() == null ? Map.of() : new LinkedHashMap<>(input.request().getApiKeys()));
        ProviderSettingDto providerSetting = input.providerSettings().get(providerName);
        if (providerSetting != null) {
            copyIfPresent(requestBody, "enabled", providerSetting.getEnabled());
            copyIfPresent(requestBody, "baseUrl", providerSetting.getBaseUrl());
            copyIfPresent(requestBody, "openAiLikeApiModels", providerSetting.getOpenAiLikeApiModels());
        }
        if (providerConfig != null) {
            requestBody.put("providerConfig", providerConfig);
        }
        return requestBody;
    }

    public Map<String, ProviderSettingDto> copyProviderSettings(Map<String, ProviderSettingDto> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return new LinkedHashMap<>(source);
    }

    private RequestContext mergeConversationId(RequestContext requestContext, String bodyConversationId) {
        String resolvedConversationId = hasText(bodyConversationId)
                ? bodyConversationId
                : requestContext == null ? null : requestContext.getConversationId();
        if (requestContext == null) {
            return new RequestContext(null, null, null, null, resolvedConversationId, Map.of(), Map.of());
        }
        if (Objects.equals(requestContext.getConversationId(), resolvedConversationId)) {
            return requestContext;
        }
        return new RequestContext(
                requestContext.getTraceId(),
                requestContext.getRequestId(),
                requestContext.getClientVersion(),
                requestContext.getWorkspaceId(),
                resolvedConversationId,
                requestContext.getHeaders(),
                requestContext.getCookies());
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private void copyIfPresent(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private String readStructuredProviderName(Object provider) {
        if (provider instanceof Map<?, ?> map) {
            Object name = map.get("name");
            return name == null ? null : Objects.toString(name, null);
        }
        return provider == null ? null : Objects.toString(provider, null);
    }

    public record ChatRequestCompatibilityInput(
            RequestContext requestContext,
            ChatRequestDto request,
            String structuredProviderName,
            Map<String, ProviderSettingDto> providerSettings) {
    }
}
