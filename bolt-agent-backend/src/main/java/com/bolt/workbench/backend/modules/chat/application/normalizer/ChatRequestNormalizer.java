package com.bolt.workbench.backend.modules.chat.application.normalizer;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.ProviderConfigRefDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatDesignSchemeDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessageDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatMessagePartDto;
import com.bolt.workbench.backend.modules.chat.api.dto.ChatModeDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.contract.parser.LegacyChatMessageModelParser;
import com.bolt.workbench.backend.modules.chat.contract.parser.LegacyChatRequestCompatibilityMapper;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessagePart;
import com.bolt.workbench.backend.modules.chat.domain.mode.ChatMode;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import com.bolt.workbench.backend.modules.context.contract.parser.LegacyModelProviderMessageParser;
import com.bolt.workbench.backend.modules.context.domain.WorkspaceFileMap;
import com.bolt.workbench.backend.modules.context.infrastructure.workspace.WorkspaceFileMapMapper;
import com.bolt.workbench.backend.modules.model.api.dto.ProviderSettingDto;
import com.bolt.workbench.backend.modules.model.application.ProviderApplicationService;
import com.bolt.workbench.backend.modules.model.domain.ModelProvider;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CompositeCredentialResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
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

    private final WorkspaceFileMapMapper workspaceFileMapMapper;
    private final ProviderApplicationService providerApplicationService;
    private final CompositeCredentialResolver compositeCredentialResolver;
    private final LegacyChatMessageModelParser legacyChatMessageModelParser;
    private final LegacyChatRequestCompatibilityMapper compatibilityMapper;
    private final LegacyModelProviderMessageParser legacyModelProviderMessageParser;

    public ChatRequestNormalizer(
            WorkspaceFileMapMapper workspaceFileMapMapper,
            ProviderApplicationService providerApplicationService,
            CompositeCredentialResolver compositeCredentialResolver,
            LegacyChatMessageModelParser legacyChatMessageModelParser,
            LegacyChatRequestCompatibilityMapper compatibilityMapper,
            LegacyModelProviderMessageParser legacyModelProviderMessageParser) {
        this.workspaceFileMapMapper = workspaceFileMapMapper;
        this.providerApplicationService = providerApplicationService;
        this.compositeCredentialResolver = compositeCredentialResolver;
        this.legacyChatMessageModelParser = legacyChatMessageModelParser;
        this.compatibilityMapper = compatibilityMapper;
        this.legacyModelProviderMessageParser = legacyModelProviderMessageParser;
    }

    /**
     * 以单一入口完成请求归一化，避免字段优先级散落到 controller 与 service。
     */
    public ChatExecutionCommand normalize(LegacyChatRequestCompatibilityMapper.ChatRequestCompatibilityInput input) {
        if (input == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "chat request is required");
        }

        WorkspaceFileMap workspaceFiles = workspaceFileMapMapper.map(input.request().getFiles());
        List<ChatMessage> messages = toMessages(input.request().getMessages());

        String providerName = resolveProviderName(input);
        ModelProvider provider = providerApplicationService.requireProvider(providerName);
        String modelName = resolveModelName(input);
        ModelSelection modelSelection = hasText(modelName) ? new ModelSelection(provider.name(), modelName) : null;

        ProviderConfigRefDto providerConfig = compatibilityMapper.resolveProviderConfig(provider.name());
        Map<String, ProviderSettingDto> providerSettings = compatibilityMapper.copyProviderSettings(input.providerSettings());
        ProviderCredentialContext credentialContext = compositeCredentialResolver.resolve(
                provider.name(),
                input.requestContext(),
                compatibilityMapper.buildCredentialRequestBody(input, provider.name(), providerConfig),
                provider.runtimeConfig());

        return ChatExecutionCommand.builder()
                .requestContext(input.requestContext())
                .messages(messages)
                .workspaceFiles(workspaceFiles)
                .providerName(provider.name())
                .modelSelection(modelSelection)
                .providerConfig(providerConfig)
                .credentialContext(credentialContext)
                .providerRuntimeConfig(provider.runtimeConfig())
                .promptId(input.request().getPromptId())
                .contextOptimization(Boolean.TRUE.equals(input.request().getContextOptimization()) && !workspaceFiles.allFiles().isEmpty())
                .chatMode(toChatMode(input.request().getChatMode()))
                .designScheme(toDesignScheme(input.request().getDesignScheme()))
                .supabaseConnection(input.request().getSupabase())
                .maxLlmSteps(resolveMaxLlmSteps(input))
                .maxResponseSegments(DEFAULT_MAX_RESPONSE_SEGMENTS)
                .enableContinuation(Boolean.TRUE)
                .enableToolCalls(hasToolInvocation(messages))
                .requestBodyApiKeys(copyStringMap(input.request().getApiKeys()))
                .providerSettings(providerSettings)
                .contextFiles(List.of())
                .continuationPolicy(new ChatContinuationPolicy(true, DEFAULT_MAX_RESPONSE_SEGMENTS))
                .build();
    }

    /**
     * 旧用户消息中的 model/provider marker 在进入应用层前统一剥离，避免污染后续 prompt。
     */
    private List<ChatMessage> toMessages(List<ChatMessageDto> sourceMessages) {
        if (sourceMessages == null || sourceMessages.isEmpty()) {
            return List.of();
        }

        List<ChatMessage> messages = new ArrayList<>(sourceMessages.size());
        for (ChatMessageDto sourceMessage : sourceMessages) {
            ChatMessageRole role = ChatMessageRole.fromValue(sourceMessage == null ? null : sourceMessage.getRole());
            Object normalizedContent = normalizeContent(role, sourceMessage == null ? null : sourceMessage.getContent());
            messages.add(new ChatMessage(
                    sourceMessage == null ? null : sourceMessage.getId(),
                    role,
                    normalizedContent,
                    toParts(sourceMessage == null ? null : sourceMessage.getParts()),
                    copyList(sourceMessage == null ? null : sourceMessage.getAnnotations()),
                    copyList(sourceMessage == null ? null : sourceMessage.getExperimentalAttachments()),
                    sourceMessage == null ? new LinkedHashMap<>() : copyObjectMap(sourceMessage.getExtra())));
        }
        return messages;
    }

    /**
     * 只对 user content 做 legacy marker 清洗，其余角色保留原始内容供后续阶段决定如何处理。
     */
    private Object normalizeContent(ChatMessageRole role, Object content) {
        if (role == ChatMessageRole.USER) {
            return legacyModelProviderMessageParser.removeLegacyMarkers(content);
        }
        return cloneContent(content);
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

    private String resolveProviderName(LegacyChatRequestCompatibilityMapper.ChatRequestCompatibilityInput input) {
        String provider = firstNonBlank(
                legacyChatMessageModelParser.parse(input.request().getMessages()).getProvider(),
                input.structuredProviderName());
        if (hasText(provider)) {
            return provider;
        }
        return providerApplicationService.defaultProvider().name();
    }

    private String resolveModelName(LegacyChatRequestCompatibilityMapper.ChatRequestCompatibilityInput input) {
        return firstNonBlank(
                legacyChatMessageModelParser.parse(input.request().getMessages()).getModel(),
                input.request().getModel());
    }

    private Integer resolveMaxLlmSteps(LegacyChatRequestCompatibilityMapper.ChatRequestCompatibilityInput input) {
        return input.request().getRuntimeOptions() != null && input.request().getRuntimeOptions().getMaxLlmSteps() != null
                ? input.request().getRuntimeOptions().getMaxLlmSteps()
                : input.request().getMaxLLMSteps();
    }

    private ChatMode toChatMode(ChatModeDto chatModeDto) {
        if (chatModeDto == null || !hasText(chatModeDto.getValue())) {
            return null;
        }
        return new ChatMode(chatModeDto.getValue());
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

    private Map<String, String> copyStringMap(Map<String, String> source) {
        if (source == null || source.isEmpty()) {
            return Map.of();
        }
        return new LinkedHashMap<>(source);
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
}
