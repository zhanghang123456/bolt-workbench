package com.bolt.workbench.backend.modules.chat.application.normalizer;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatDesignSchemeDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessageDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessagePartDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatRequestDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;

/**
 * 把兼容请求快照归一化为应用层命令，统一收口模型选择、文件映射与凭据解析。
 */
@Component
public class ChatRequestNormalizer {

    static final int DEFAULT_MAX_RESPONSE_SEGMENTS = 2;

    private final ProviderApplicationService providerApplicationService;

    public ChatRequestNormalizer(ProviderApplicationService providerApplicationService) {
        this.providerApplicationService = providerApplicationService;
    }

    /**
     * `/api/chat` 只消费收口后的保留字段，不再接住 legacy files/prompt/凭证/context 开关。
     */
    public ChatExecutionCommand normalize(ChatRequestDto request, RequestContext requestContext) {
        if (request == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "chat request is required");
        }

        List<ChatMessage> messages = toMessages(request.getMessages());
        String providerName = resolveProviderName(request);
        ModelProvider provider = providerApplicationService.requireProvider(providerName);
        String modelName = blankToNull(request.getModel());
        ModelSelection modelSelection = hasText(modelName) ? new ModelSelection(provider.name(), modelName) : null;
        ProviderConfigRefDto providerConfig = null;

        return ChatExecutionCommand.builder()
                .requestContext(mergeConversationId(requestContext, request.getConversationId()))
                .messages(messages)
                .providerName(provider.name())
                .modelSelection(modelSelection)
                .providerConfig(providerConfig)
                .designScheme(toDesignScheme(request.getDesignScheme()))
                .supabaseConnection(request.getSupabase())
                .maxLlmSteps(request.getMaxLLMSteps())
                .maxResponseSegments(DEFAULT_MAX_RESPONSE_SEGMENTS)
                .enableContinuation(Boolean.TRUE)
                .enableToolCalls(hasToolInvocation(messages))
                .continuationPolicy(new ChatContinuationPolicy(true, DEFAULT_MAX_RESPONSE_SEGMENTS))
                .build();
    }

    /**
     * DTO 到领域消息的转换保持最小化，只负责复制角色、内容与 part 结构。
     */
    private List<ChatMessage> toMessages(List<ChatMessageDto> sourceMessages) {
        if (sourceMessages == null || sourceMessages.isEmpty()) {
            return List.of();
        }

        List<ChatMessage> messages = new ArrayList<>(sourceMessages.size());
        for (ChatMessageDto sourceMessage : sourceMessages) {
            ChatMessageRole role = ChatMessageRole.fromValue(sourceMessage == null ? null : sourceMessage.getRole());
            messages.add(new ChatMessage(
                    sourceMessage == null ? null : sourceMessage.getId(),
                    role,
                    cloneContent(sourceMessage == null ? null : sourceMessage.getContent()),
                    toParts(sourceMessage == null ? null : sourceMessage.getParts()),
                    copyList(sourceMessage == null ? null : sourceMessage.getAnnotations()),
                    copyList(sourceMessage == null ? null : sourceMessage.getExperimentalAttachments()),
                    sourceMessage == null ? new LinkedHashMap<>() : copyObjectMap(sourceMessage.getExtra())));
        }
        return messages;
    }

    private List<ChatMessagePart> toParts(List<ChatMessagePartDto> sourceParts) {
        if (sourceParts == null || sourceParts.isEmpty()) {
            return List.of();
        }

        List<ChatMessagePart> parts = new ArrayList<>(sourceParts.size());
        for (ChatMessagePartDto sourcePart : sourceParts) {
            parts.add(new ChatMessagePart(
                    sourcePart == null ? null : sourcePart.getType(),
                    sourcePart == null ? null : sourcePart.getText(),
                    sourcePart == null ? null : sourcePart.getMimeType(),
                    sourcePart == null ? null : cloneContent(sourcePart.getData()),
                    sourcePart == null ? null : cloneContent(sourcePart.getToolInvocation()),
                    sourcePart == null ? new LinkedHashMap<>() : copyObjectMap(sourcePart.getExtra())));
        }
        return parts;
    }

    private String resolveProviderName(ChatRequestDto request) {
        String provider = readStructuredProviderName(request == null ? null : request.getProvider());
        if (hasText(provider)) {
            return provider;
        }
        return providerApplicationService.defaultProvider().name();
    }

    private Object toDesignScheme(ChatDesignSchemeDto designSchemeDto) {
        if (designSchemeDto == null) {
            return null;
        }
        if (designSchemeDto.getExtra() == null || designSchemeDto.getExtra().isEmpty()) {
            return designSchemeDto.getValue();
        }
        Map<String, Object> value = new LinkedHashMap<>();
        if (designSchemeDto.getValue() != null) {
            value.put("value", designSchemeDto.getValue());
        }
        value.putAll(designSchemeDto.getExtra());
        return value;
    }

    private boolean hasToolInvocation(List<ChatMessage> messages) {
        if (messages == null || messages.isEmpty()) {
            return false;
        }
        for (ChatMessage message : messages) {
            if (message.getParts() == null) {
                continue;
            }
            for (ChatMessagePart part : message.getParts()) {
                if (part != null && "tool-invocation".equals(part.getType())) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<Object> copyList(List<Object> source) {
        if (source == null || source.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(source);
    }

    private Map<String, Object> copyObjectMap(Map<String, Object> source) {
        if (source == null || source.isEmpty()) {
            return new LinkedHashMap<>();
        }
        return new LinkedHashMap<>(source);
    }

    private Object cloneContent(Object content) {
        if (content instanceof Map<?, ?> map) {
            Map<String, Object> cloned = new LinkedHashMap<>();
            map.forEach((key, value) -> cloned.put(String.valueOf(key), value));
            return cloned;
        }
        if (content instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        return content;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (hasText(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * provider 字段只认 `{name}` 或直接字符串，避免再次把旧 provider metadata 混入主链路。
     */
    private String readStructuredProviderName(Object provider) {
        if (provider instanceof Map<?, ?> map) {
            Object name = map.get("name");
            return name == null ? null : blankToNull(Objects.toString(name, null));
        }
        return provider == null ? null : blankToNull(Objects.toString(provider, null));
    }

    /**
     * 会话 ID 继续允许 body 可选覆盖，但不再借助 legacy compatibility mapper 承载其它字段合并。
     */
    private RequestContext mergeConversationId(RequestContext requestContext, String bodyConversationId) {
        String resolvedConversationId = hasText(bodyConversationId)
                ? bodyConversationId.trim()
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

    private String blankToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }
}
