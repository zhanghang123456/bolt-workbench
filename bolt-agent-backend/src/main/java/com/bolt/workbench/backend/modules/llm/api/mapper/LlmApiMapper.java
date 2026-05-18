package com.bolt.workbench.backend.modules.llm.api.mapper;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.dto.CommonRequestMetadataDto;
import com.bolt.workbench.backend.common.dto.ModelSelectionDto;
import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.response.CommonResponseMetadataDto;
import com.bolt.workbench.backend.contract.parser.BoltContractMessageParser;
import com.bolt.workbench.backend.modules.llm.api.dto.EnhancePromptRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmCallRequestDto;
import com.bolt.workbench.backend.modules.llm.api.dto.LlmRuntimeOptionsDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.LlmCallResponseDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.LlmUsageDto;
import com.bolt.workbench.backend.modules.llm.api.dto.response.ProviderErrorResponseDto;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionCommand;
import com.bolt.workbench.backend.modules.llm.application.LlmExecutionResult;
import com.bolt.workbench.backend.modules.llm.application.PromptEnhancementCommand;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Map;

import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

@Component
@RequiredArgsConstructor
public class LlmApiMapper {

    private final BoltContractMessageParser boltContractMessageParser;

    /**
     * 将 legacy /api/llmcall 请求归一化为应用层命令。
     * model 允许为空，交由 runtime profile 的 defaultModel 兜底；provider 仍在边界处必填。
     */
    public LlmExecutionCommand toExecutionCommand(LlmCallRequestDto request) {
        String rawMessage = requireMessage(request == null ? null : request.getMessage(), "message");
        ModelSelectionDto fallbackSelection = boltContractMessageParser.parse(rawMessage);
        ModelSelection normalizedSelection = normalizeModelSelection(
                request == null ? null : request.getModelSelection(),
                request == null ? null : request.getModel(),
                readProviderName(request),
                fallbackSelection);

        String normalizedMessage = shouldStripLegacyPrefixes(request, fallbackSelection)
                ? boltContractMessageParser.stripPrefixes(rawMessage)
                : rawMessage;

        return new LlmExecutionCommand(
                toRequestContext(request == null ? null : request.getMetadata()),
                normalizedSelection,
                normalizedSelection.getProvider(),
                LlmPrompt.singleUserMessage(request == null ? null : request.getSystem(), normalizedMessage),
                toExecutionOptions(request == null ? null : request.getOptions(), request == null ? null : request.getStreamOutput()),
                request == null || request.getApiKeys() == null ? Map.of() : request.getApiKeys(),
                request == null ? null : request.getProviderConfig());
    }

    public PromptEnhancementCommand toPromptEnhancementCommand(EnhancePromptRequestDto request) {
        String rawMessage = requireMessage(request == null ? null : request.getMessage(), "message");
        ModelSelectionDto fallbackSelection = boltContractMessageParser.parse(rawMessage);
        ModelSelection normalizedSelection = normalizeModelSelection(
                request == null ? null : request.getModelSelection(),
                request == null ? null : request.getModel(),
                readProviderName(request),
                fallbackSelection);

        String normalizedPrompt = shouldStripLegacyPrefixes(request, fallbackSelection)
                ? boltContractMessageParser.stripPrefixes(rawMessage)
                : rawMessage;

        return new PromptEnhancementCommand(
                toRequestContext(request == null ? null : request.getMetadata()),
                normalizedSelection,
                normalizedSelection.getProvider(),
                normalizedPrompt,
                toExecutionOptions(request == null ? null : request.getOptions(), null),
                request == null || request.getApiKeys() == null ? Map.of() : request.getApiKeys(),
                request == null ? null : request.getProviderConfig());
    }

    public LlmCallResponseDto toResponseDto(LlmExecutionResult result) {
        if (result == null) {
            return new LlmCallResponseDto(null, null, null, null, null);
        }
        return new LlmCallResponseDto(
                result.getText(),
                result.getFinishReason(),
                toUsageDto(result.getUsage()),
                result.getProviderMetadata(),
                result.getMetadata());
    }

    public ProviderErrorResponseDto toProviderErrorResponse(
            Throwable throwable,
            int statusCode,
            boolean retryable,
            String provider,
            CommonResponseMetadataDto metadata) {
        String message = throwable == null ? null : throwable.getMessage();
        return new ProviderErrorResponseDto(true, message, statusCode, retryable, provider, metadata);
    }

    public CommonResponseMetadataDto toResponseMetadata(RequestContext requestContext) {
        if (requestContext == null) {
            return null;
        }
        return new CommonResponseMetadataDto(
                requestContext.getTraceId(),
                requestContext.getRequestId(),
                Map.of());
    }

    private String readProviderName(LlmCallRequestDto request) {
        return request == null || request.getProvider() == null ? null : request.getProvider().getName();
    }

    private String readProviderName(EnhancePromptRequestDto request) {
        return request == null || request.getProvider() == null ? null : request.getProvider().getName();
    }

    private boolean shouldStripLegacyPrefixes(Object request, ModelSelectionDto fallbackSelection) {
        if (fallbackSelection == null) {
            return false;
        }
        boolean fallbackHasData = hasText(fallbackSelection.getModel()) || hasText(fallbackSelection.getProvider());
        if (!fallbackHasData) {
            return false;
        }
        if (request instanceof LlmCallRequestDto callRequest) {
            return callRequest.getModelSelection() == null && !hasText(callRequest.getModel()) && !hasText(readProviderName(callRequest));
        }
        if (request instanceof EnhancePromptRequestDto enhanceRequest) {
            return enhanceRequest.getModelSelection() == null && !hasText(enhanceRequest.getModel()) && !hasText(readProviderName(enhanceRequest));
        }
        return false;
    }

    private ModelSelection normalizeModelSelection(
            ModelSelectionDto requestSelection,
            String legacyModel,
            String legacyProvider,
            ModelSelectionDto fallbackSelection) {
        String provider = firstNonBlank(
                requestSelection == null ? null : requestSelection.getProvider(),
                legacyProvider,
                fallbackSelection == null ? null : fallbackSelection.getProvider());
        String model = firstNonBlank(
                requestSelection == null ? null : requestSelection.getModel(),
                legacyModel,
                fallbackSelection == null ? null : fallbackSelection.getModel());

        if (!hasText(provider)) {
            throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
        }
        return new ModelSelection(provider, model);
    }

    private String requireMessage(String message, String fieldName) {
        return requireText(message, fieldName + " is required");
    }

    private LlmExecutionOptions toExecutionOptions(LlmRuntimeOptionsDto options, Boolean streamOutput) {
        if (options == null) {
            return LlmExecutionOptions.builder()
                    .streamOutput(normalizeStreamOutput(streamOutput))
                    .build();
        }
        return LlmExecutionOptions.builder()
                .temperature(options.getTemperature())
                .maxTokens(options.getMaxTokens())
                .maxCompletionTokens(options.getMaxCompletionTokens())
                .toolChoiceNone(options.getToolChoiceNone())
                .reasoningModel(options.getReasoningModel())
                .streamOutput(normalizeStreamOutput(streamOutput))
                .build();
    }

    private Boolean normalizeStreamOutput(Boolean streamOutput) {
        return Boolean.TRUE.equals(streamOutput);
    }

    private RequestContext toRequestContext(CommonRequestMetadataDto metadata) {
        if (metadata == null) {
            return null;
        }
        return new RequestContext(
                metadata.getTraceId(),
                metadata.getRequestId(),
                metadata.getClientVersion(),
                metadata.getWorkspaceId(),
                metadata.getConversationId(),
                Map.of(),
                Map.of());
    }

    private LlmUsageDto toUsageDto(LlmUsage usage) {
        if (usage == null) {
            return null;
        }
        return new LlmUsageDto(usage.getInputTokens(), usage.getOutputTokens(), usage.getTotalTokens());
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
