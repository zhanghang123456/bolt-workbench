package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.LocalRuntimeUrlResolver;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.ProviderNameAliases;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.anthropic.AnthropicStreamingChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.googleai.GeminiThinkingConfig;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiStreamingChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.ollama.OllamaStreamingChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import dev.langchain4j.model.openai.OpenAiStreamingChatModel;
import org.springframework.stereotype.Component;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

@Component
public class ProviderModelFactoryRouter {

    private static final String GEMINI_25_FLASH_PREFIX = "gemini-2.5-flash";
    private static final GeminiThinkingConfig GEMINI_FLASH_THINKING_DISABLED = GeminiThinkingConfig.builder()
            .thinkingBudget(0)
            .build();

    private final LocalRuntimeUrlResolver localRuntimeUrlResolver;

    public ProviderModelFactoryRouter(LocalRuntimeUrlResolver localRuntimeUrlResolver) {
        this.localRuntimeUrlResolver = localRuntimeUrlResolver;
    }

    /**
     * 统一从 runtime profile 读取 provider/model/endpoint/credential，避免调用方自行拆解配置细节。
     */
    public ChatModel createChatModel(ProviderRuntimeProfile runtimeProfile) {
        requireRuntimeProfile(runtimeProfile);
        String providerName = canonicalProvider(runtimeProfile);
        return switch (providerName) {
            case "OpenAI" -> buildOpenAiChat(runtimeProfile);
            case "Anthropic" -> buildAnthropicChat(runtimeProfile);
            case "Google" -> buildGoogleChat(runtimeProfile);
            case "Deepseek" -> buildDeepseekChat(runtimeProfile);
            case "OpenRouter" -> buildOpenRouterChat(runtimeProfile);
            case "Ollama" -> buildOllamaChat(runtimeProfile);
            case "LMStudio" -> buildLmStudioChat(runtimeProfile);
            case "OpenAILike" -> buildOpenAiCompatibleChat(runtimeProfile);
            default -> throw new BizException(ErrorCodes.INVALID_PROVIDER, "Unsupported provider", details("provider", providerName));
        };
    }

    /**
     * 流式模型构建与同步模型共用同一 profile 事实，保证 endpoint 与 credential 行为一致。
     */
    public StreamingChatModel createStreamingChatModel(ProviderRuntimeProfile runtimeProfile) {
        requireRuntimeProfile(runtimeProfile);
        String providerName = canonicalProvider(runtimeProfile);
        return switch (providerName) {
            case "OpenAI" -> buildOpenAiStreaming(runtimeProfile);
            case "Anthropic" -> buildAnthropicStreaming(runtimeProfile);
            case "Google" -> buildGoogleStreaming(runtimeProfile);
            case "Deepseek" -> buildDeepseekStreaming(runtimeProfile);
            case "OpenRouter" -> buildOpenRouterStreaming(runtimeProfile);
            case "Ollama" -> buildOllamaStreaming(runtimeProfile);
            case "LMStudio" -> buildLmStudioStreaming(runtimeProfile);
            case "OpenAILike" -> buildOpenAiCompatibleStreaming(runtimeProfile);
            default -> throw new BizException(ErrorCodes.INVALID_PROVIDER, "Unsupported provider", details("provider", providerName));
        };
    }

    /**
     * OpenAI 同步模型直接复用 runtime profile 中的模型名、鉴权与可选 baseUrl。
     */
    private OpenAiChatModel buildOpenAiChat(ProviderRuntimeProfile runtimeProfile) {
        OpenAiChatModel.OpenAiChatModelBuilder builder = OpenAiChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .apiKey(requireApiKey(runtimeProfile));
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * OpenAI 流式模型与同步模型共享同一 profile 事实，避免 endpoint 漂移。
     */
    private OpenAiStreamingChatModel buildOpenAiStreaming(ProviderRuntimeProfile runtimeProfile) {
        OpenAiStreamingChatModel.OpenAiStreamingChatModelBuilder builder = OpenAiStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .apiKey(requireApiKey(runtimeProfile));
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * Anthropic 保持项目既有版本/beta 参数，同时允许 runtime profile 覆盖 baseUrl。
     */
    private AnthropicChatModel buildAnthropicChat(ProviderRuntimeProfile runtimeProfile) {
        AnthropicChatModel.AnthropicChatModelBuilder builder = AnthropicChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .apiKey(requireApiKey(runtimeProfile))
                .version("2023-06-01")
                .beta("output-128k-2025-02-19");
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * Anthropic 流式模型沿用同一固定参数，避免 sync/stream 请求头行为分叉。
     */
    private AnthropicStreamingChatModel buildAnthropicStreaming(ProviderRuntimeProfile runtimeProfile) {
        AnthropicStreamingChatModel.AnthropicStreamingChatModelBuilder builder = AnthropicStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .apiKey(requireApiKey(runtimeProfile))
                .version("2023-06-01")
                .beta("output-128k-2025-02-19");
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * Google Gemini 统一从 runtime profile 取 apiKey/baseUrl，避免额外 provider 分支。
     */
    private GoogleAiGeminiChatModel buildGoogleChat(ProviderRuntimeProfile runtimeProfile) {
        GoogleAiGeminiChatModel.GoogleAiGeminiChatModelBuilder builder = GoogleAiGeminiChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .apiKey(requireApiKey(runtimeProfile));
        configureGoogleFlashThinking(builder, runtimeProfile.getModel());
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * Google 流式模型与同步模型共享同一 endpoint/credential 解析结果。
     */
    private GoogleAiGeminiStreamingChatModel buildGoogleStreaming(ProviderRuntimeProfile runtimeProfile) {
        GoogleAiGeminiStreamingChatModel.GoogleAiGeminiStreamingChatModelBuilder builder = GoogleAiGeminiStreamingChatModel
                .builder()
                .modelName(runtimeProfile.getModel())
                .apiKey(requireApiKey(runtimeProfile));
        configureGoogleFlashThinking(builder, runtimeProfile.getModel());
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if (baseUrl != null) {
            builder.baseUrl(baseUrl);
        }
        return builder.build();
    }

    /**
     * Gemini 2.5 Flash 默认启用 thinking；后端非推理调用显式关闭，避免额外思考预算影响 llmcall。
     */
    private void configureGoogleFlashThinking(GoogleAiGeminiChatModel.GoogleAiGeminiChatModelBuilder builder, String model) {
        if (isGemini25Flash(model)) {
            builder.thinkingConfig(GEMINI_FLASH_THINKING_DISABLED);
        }
    }

    /**
     * 流式 Chat 与同步调用保持相同 thinking 配置，避免 /api/chat 与 /api/llmcall 行为分叉。
     */
    private void configureGoogleFlashThinking(GoogleAiGeminiStreamingChatModel.GoogleAiGeminiStreamingChatModelBuilder builder, String model) {
        if (isGemini25Flash(model)) {
            builder.thinkingConfig(GEMINI_FLASH_THINKING_DISABLED);
        }
    }

    /**
     * 只匹配 Flash 家族，避免对不能关闭 thinking 的 Gemini 2.5 Pro 写入无效配置。
     */
    private boolean isGemini25Flash(String model) {
        return model != null && model.toLowerCase().startsWith(GEMINI_25_FLASH_PREFIX);
    }

    /**
     * DeepSeek 走 OpenAI-compatible 协议，默认使用官方根 baseUrl 而不是 OpenAI 的 `/v1` 路径。
     */
    private OpenAiChatModel buildDeepseekChat(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, "https://api.deepseek.com", false))
                .apiKey(requireApiKey(runtimeProfile))
                .returnThinking(true)
                .build();
    }

    /**
     * DeepSeek 流式模型与同步模型复用相同 endpoint 与 credential，保持 runtime profile 行为一致。
     */
    private OpenAiStreamingChatModel buildDeepseekStreaming(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, "https://api.deepseek.com", false))
                .apiKey(requireApiKey(runtimeProfile))
                .returnThinking(true)
                .accumulateToolCallId(false)
                .build();
    }

    /**
     * OpenRouter 默认兜底官方 baseUrl，但优先尊重 runtime profile 已解析出的 endpoint。
     */
    private OpenAiChatModel buildOpenRouterChat(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, "https://openrouter.ai/api/v1", false))
                .apiKey(requireApiKey(runtimeProfile))
                .build();
    }

    /**
     * OpenRouter 流式构造与同步保持完全对齐，避免 profile 生效范围不一致。
     */
    private OpenAiStreamingChatModel buildOpenRouterStreaming(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, "https://openrouter.ai/api/v1", false))
                .apiKey(requireApiKey(runtimeProfile))
                .build();
    }

    /**
     * Ollama 只依赖本地 endpoint，不要求显式 API Key。
     */
    private OllamaChatModel buildOllamaChat(ProviderRuntimeProfile runtimeProfile) {
        return OllamaChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, null, true))
                .numCtx(32768)
                .build();
    }

    /**
     * Ollama 流式模型继续使用本地运行时地址转换，兼容容器内访问宿主机。
     */
    private OllamaStreamingChatModel buildOllamaStreaming(ProviderRuntimeProfile runtimeProfile) {
        return OllamaStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, null, true))
                .numCtx(32768)
                .build();
    }

    /**
     * LMStudio 仍然补 `/v1` 后缀，保持 OpenAI-compatible 接口契约不变。
     */
    private OpenAiChatModel buildLmStudioChat(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(appendSuffix(resolveRequiredBaseUrl(runtimeProfile, "http://localhost:1234", true), "/v1"))
                .apiKey("lmstudio")
                .build();
    }

    /**
     * LMStudio 流式模型沿用同一固定 API key 与本地地址拼接规则。
     */
    private OpenAiStreamingChatModel buildLmStudioStreaming(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(appendSuffix(resolveRequiredBaseUrl(runtimeProfile, "http://localhost:1234", true), "/v1"))
                .apiKey("lmstudio")
                .build();
    }

    /**
     * OpenAI-like provider 必须显式提供 baseUrl，避免误落到不确定默认值。
     */
    private OpenAiChatModel buildOpenAiCompatibleChat(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, null, false))
                .apiKey(requireApiKey(runtimeProfile))
                .build();
    }

    /**
     * OpenAI-like 流式模型与同步模型共用同一 endpoint 校验逻辑。
     */
    private OpenAiStreamingChatModel buildOpenAiCompatibleStreaming(ProviderRuntimeProfile runtimeProfile) {
        return OpenAiStreamingChatModel.builder()
                .modelName(runtimeProfile.getModel())
                .baseUrl(resolveRequiredBaseUrl(runtimeProfile, null, false))
                .apiKey(requireApiKey(runtimeProfile))
                .build();
    }

    /**
     * provider 名称统一走 alias 归一化，避免 profile 中的 legacy 名称影响工厂分发。
     */
    private String canonicalProvider(ProviderRuntimeProfile runtimeProfile) {
        String provider = runtimeProfile == null ? null : runtimeProfile.getProvider();
        String canonical = ProviderNameAliases.canonicalize(provider);
        if (canonical == null) {
            throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider is required");
        }
        return canonical;
    }

    /**
     * 只有模型创建附近才读取明文 apiKey，缺失时返回统一 credential 错误。
     */
    private String requireApiKey(ProviderRuntimeProfile runtimeProfile) {
        ProviderRuntimeCredential credential = runtimeProfile == null ? null : runtimeProfile.getRuntimeCredential();
        if (credential == null || credential.getApiKey() == null || credential.getApiKey().isBlank()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing api key", details("provider", runtimeProfile == null ? null : runtimeProfile.getProvider()));
        }
        return credential.getApiKey();
    }

    /**
     * 对必须要求 baseUrl 的 provider 执行统一兜底与本地地址转换。
     */
    private String resolveRequiredBaseUrl(ProviderRuntimeProfile runtimeProfile, String fallback, boolean localRuntime) {
        String baseUrl = normalizeBaseUrl(resolveBaseUrl(runtimeProfile));
        if ((baseUrl == null || baseUrl.isBlank()) && fallback != null) {
            baseUrl = fallback;
        }
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing baseUrl", details("provider", runtimeProfile == null ? null : runtimeProfile.getProvider()));
        }
        return localRuntime ? localRuntimeUrlResolver.resolve(baseUrl) : baseUrl;
    }

    /**
     * endpoint 读取收口到 helper，避免各 provider 自己判断 endpoint 判空。
     */
    private String resolveBaseUrl(ProviderRuntimeProfile runtimeProfile) {
        return runtimeProfile == null || runtimeProfile.getEndpoint() == null ? null : runtimeProfile.getEndpoint().getBaseUrl();
    }

    /**
     * 统一去掉尾部 `/`，避免不同 provider builder 生成重复路径。
     */
    private String normalizeBaseUrl(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return null;
        }
        return baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    /**
     * 仅在缺少固定后缀时补齐，防止重复拼接 `/v1`。
     */
    private String appendSuffix(String baseUrl, String suffix) {
        if (baseUrl == null || baseUrl.isBlank()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Missing baseUrl");
        }
        if (baseUrl.endsWith(suffix)) {
            return baseUrl;
        }
        return baseUrl + suffix;
    }

    /**
     * runtime profile 至少要包含 provider 与 model，避免后续错误落到第三方 builder 内部。
     */
    private void requireRuntimeProfile(ProviderRuntimeProfile runtimeProfile) {
        ProviderRuntimeProfile safeProfile = requireNonNull(runtimeProfile, "runtime profile is required");
        requireText(safeProfile.getProvider(), "provider is required");
        requireText(safeProfile.getModel(), "model is required");
    }
}
