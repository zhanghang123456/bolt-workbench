package com.bolt.workbench.backend.compatibility.parser;

import com.bolt.workbench.backend.common.dto.CommonRequestMetadataDto;
import com.bolt.workbench.backend.common.dto.ModelSelectionDto;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BoltContractRequestMapper {

    private final BoltContractMessageParser boltContractMessageParser;

    public CommonRequestMetadataDto mapRequestMetadata(RequestContext requestContext) {
        return new CommonRequestMetadataDto(
                requestContext.getTraceId(),
                requestContext.getRequestId(),
                requestContext.getClientVersion(),
                requestContext.getWorkspaceId(),
                requestContext.getConversationId(),
                Map.of());
    }

    public ModelSelectionDto mapModelSelection(Map<String, Object> requestBody) {
        String model = readString(requestBody, "model");
        String provider = readProvider(requestBody.get("provider"));

        ModelSelectionDto parsedFromContractMessage = parseFromContractMessage(requestBody);
        if (isBlank(model)) {
            model = parsedFromContractMessage.getModel();
        }
        if (isBlank(provider)) {
            provider = parsedFromContractMessage.getProvider();
        }

        return new ModelSelectionDto(provider, model);
    }

    public ProviderConfigRefDto mapProviderConfigRef(String provider) {
        if (isBlank(provider)) {
            return null;
        }
        // Verified against current legacy request/consumer paths: provider settings are addressed implicitly as providers[provider].
        return new ProviderConfigRefDto(provider, "providers." + provider);
    }

    private ModelSelectionDto parseFromContractMessage(Map<String, Object> requestBody) {
        Object message = requestBody.get("message");
        if (message instanceof String text) {
            return boltContractMessageParser.parse(text);
        }

        Object messages = requestBody.get("messages");
        if (messages instanceof List<?> list && !list.isEmpty()) {
            Object lastMessage = list.get(list.size() - 1);
            if (lastMessage instanceof Map<?, ?> map) {
                Object content = map.get("content");
                if (content != null) {
                    return boltContractMessageParser.parse(Objects.toString(content, null));
                }
            }
        }

        return new ModelSelectionDto();
    }

    private String readProvider(Object provider) {
        if (provider instanceof Map<?, ?> map) {
            Object name = map.get("name");
            return name == null ? null : Objects.toString(name, null);
        }
        return provider == null ? null : Objects.toString(provider, null);
    }

    private String readString(Map<String, Object> requestBody, String key) {
        Object value = requestBody.get(key);
        return value == null ? null : Objects.toString(value, null);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
