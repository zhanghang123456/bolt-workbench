package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.LocalRuntimeUrlResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.anthropic.AnthropicStreamingChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiStreamingChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaStreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class ProviderModelFactoryRouter {

    private final LocalRuntimeUrlResolver localRuntimeUrlResolver;

    public ProviderModelFactoryRouter(LocalRuntimeUrlResolver localRuntimeUrlResolver) {
        this.localRuntimeUrlResolver = localRuntimeUrlResolver;
    }

    public ChatModel createChatModel(ModelSelection selection, ProviderCredentialContext context) {
        requireSelection(selection);
        String providerName = canonicalProvider(selection, context);
        return switch (providerName) {
            case "OpenAI" -> buildOpenAiChat(selection, context);
            case "Anthropic" -> buildAnthropicChat(selection, context);
            case "Google" -> buildGoogleChat(selection, context);
            case "OpenRouter" -> buildOpenRouterChat(selection, context);
            case "Ollama" -> buildOllamaChat(selection, context);
            case "LMStudio" -> buildLmStudioChat(selection, context);
            case "OpenAILike" -> buildOpenAiCompatibleChat(selection, context);
            default -> throw new BizException(ErrorCodes.INVALID_PROVIDER, "Unsupported provider", Map.of("provider", providerName));
        };
    }

    public StreamingChatModel createStreamingChatModel(ModelSelection selection, ProviderCredentialContext context) {
        requireSelection(selection);
        String providerName = canonicalProvider(selection, context);
        return switch (providerName) {
            case "OpenAI" -> buildOpenAiStreaming(selection, context);
            case "Anthropic" -> buildAnthropicStreaming(selection, context);
            case "Google" -> buildGoogleStreaming(selection, context);
            case "OpenRouter" -> buildOpenRouterStreaming(selection, context);
            case "Ollama" -> buildOllamaStreaming(selection, context);
            case "LMStudio" -> buildLmStudioStreaming(selection, context);
            case "OpenAILike" -> buildOpenAiCompatibleStreaming(selection, context);
            default -> throw new BizException(ErrorCodes.INVALID_PROVIDER, "Unsupported provider", Map.of("provider", providerName));
        };
    }

    private OpenAiChatModel buildOpenAiChat(ModelSelection selection, ProviderCredentialContext context) {
        OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                .modelName(selection.getModel())
                .apiKey(requireApiKey(context, selection.getProvider()));
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    private OpenAiStreamingChatModel buildOpenAiStreaming(ModelSelection selection, ProviderCredentialContext context) {
        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder = OpenAiStreamingChatModel.builder()
                .modelName(selection.getModel())
                .apiKey(requireApiKey(context, selection.getProvider()));
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    private AnthropicChatModel buildAnthropicChat(ModelSelection selection, ProviderCredentialContext context) {
        AnthropicChatModel.AnthropicChatModelBuilder builder = AnthropicChatModel.builder()
                .modelName(selection.getModel())
                .apiKey(requireApiKey(context, selection.getProvider()))
                .version("2023-06-01")
                .beta("output-128k-2025-02-19");
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    private AnthropicStreamingChatModel buildAnthropicStreaming(ModelSelection selection, ProviderCredentialContext context) {
        AnthropicStreamingChatModel.AnthropicStreamingChatModelBuilder builder = AnthropicStreamingChatModel.builder()
                .modelName(selection.getModel())
                .apiKey(requireApiKey(context, selection.getProvider()))
                .version("2023-06-01")
                .beta("output-128k-2025-02-19");
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    private GoogleAiGeminiChatModel buildGoogleChat(ModelSelection selection, ProviderCredentialContext context) {
        GoogleAiGeminiChatModel.GoogleAiGeminiChatModelBuilder builder = GoogleAiGeminiChatModel.builder()
                .modelName(selection.getModel())
                .apiKey(requireApiKey(context, selection.getProvider()));
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    private GoogleAiGeminiStreamingChatModel buildGoogleStreaming(ModelSelection selection, ProviderCredentialContext context) {
        GoogleAiGeminiStreamingChatModel.GoogleAiGeminiStreamingChatModelBuilder builder = GoogleAiGeminiStreamingChatModel
                .builder()
                .modelName(selection.getModel())
                .apiKey(requireApiKey(context, selection.getProvider()));
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    private OpenAiChatModel buildOpenRouterChat(ModelSelection selection, ProviderCredentialContext context) {
        return OpenAiChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(resolveRequiredBaseUrl(context, "https://openrouter.ai/api/v1", false))
                .apiKey(requireApiKey(context, selection.getProvider()))
                .build();
    }

    private OpenAiStreamingChatModel buildOpenRouterStreaming(ModelSelection selection, ProviderCredentialContext context) {
        return OpenAiStreamingChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(resolveRequiredBaseUrl(context, "https://openrouter.ai/api/v1", false))
                .apiKey(requireApiKey(context, selection.getProvider()))
                .build();
    }

    private OllamaChatModel buildOllamaChat(ModelSelection selection, ProviderCredentialContext context) {
        return OllamaChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(resolveRequiredBaseUrl(context, null, true))
                .numCtx(32768)
                .build();
    }

    private OllamaStreamingChatModel buildOllamaStreaming(ModelSelection selection, ProviderCredentialContext context) {
        return OllamaStreamingChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(resolveRequiredBaseUrl(context, null, true))
                .numCtx(32768)
                .build();
    }

    private OpenAiChatModel buildLmStudioChat(ModelSelection selection, ProviderCredentialContext context) {
        return OpenAiChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(appendSuffix(resolveRequiredBaseUrl(context, "http://localhost:1234", true), "/v1"))
                .apiKey("lmstudio")
                .build();
    }

    private OpenAiStreamingChatModel buildLmStudioStreaming(ModelSelection selection, ProviderCredentialContext context) {
        return OpenAiStreamingChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(appendSuffix(resolveRequiredBaseUrl(context, "http://localhost:1234", true), "/v1"))
                .apiKey("lmstudio")
                .build();
    }

    private OpenAiChatModel buildOpenAiCompatibleChat(ModelSelection selection, ProviderCredentialContext context) {
        return OpenAiChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(resolveRequiredBaseUrl(context, null, false))
                .apiKey(requireApiKey(context, selection.getProvider()))
                .build();
    }

    private OpenAiStreamingChatModel buildOpenAiCompatibleStreaming(ModelSelection selection, ProviderCredentialContext context) {
        return OpenAiStreamingChatModel.builder()
                .modelName(selection.getModel())
                .baseUrl(resolveRequiredBaseUrl(context, null, false))
                .apiKey(requireApiKey(context, selection.getProvider()))
                .build();
    }

    private String canonicalProvider(ModelSelection selection, ProviderCredentialContext context) {
        String provider = selection.getProvider();
        if (provider == null || provider.isBlank()) {
            provider = context == null ? null : context.getProviderName();
        }
        String canonical = ProviderNameAliases.canonicalize(provider);
        if (canonical == null) {
            throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
        }
        return canonical;
    }

    private String requireApiKey(ProviderCredentialContext context, String provider) {
        if (context == null || context.getApiKey() == null || context.getApiKey().isBlank()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key", details("provider", provider));
        }
        return context.getApiKey();
    }

    private String resolveRequiredBaseUrl(ProviderCredentialContext context, String fallback, boolean localRuntime) {
        String baseUrl = normalizeBaseUrl(context == null ? null : context.getBaseUrl());
        if ((baseUrl == null || baseUrl.isBlank()) && fallback != null) {
            baseUrl = fallback;
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing baseUrl", details("provider", context == null ? null : context.getProviderName()));
        }
        return localRuntime ? localRuntimeUrlResolver.resolve(baseUrl) : baseUrl;
    }

    private String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return null;
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    private String appendSuffix(String baseUrl, String suffix) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing baseUrl");
        }
        if (baseUrl.endsWith(suffix)) {
            return baseUrl;
        }
        return baseUrl + suffix;
    }

    private void requireSelection(ModelSelection selection) {
        if (selection == null) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "model selection is required");
        }
        if (selection.getModel() == null || selection.getModel().isBlank()) {
            throw new BizException(ErrorCodes.INVALID_REQUEST, "model is required");
        }
    }

    private Map<String, Object> details(String key, Object value) {
        return value == null ? Map.of() : Map.of(key, value);
    }
}
