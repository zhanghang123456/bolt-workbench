package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilityConfidence;
import com.bolt.workbench.backend.modules.model.domain.capability.CapabilitySupport;
import com.bolt.workbench.backend.modules.model.domain.capability.CodingCapability;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilitySource;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelLifecycleStatus;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.LocalRuntimeUrlResolver;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.googleai.GeminiThinkingConfig;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiStreamingChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import java.lang.reflect.Field;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class ProviderModelFactoryRouterTest {

    /**
     * 验证 router 直接消费 runtime profile，且 provider/model/baseUrl 与 profile 保持一致。
     */
    @Test
    void shouldRouteProvidersAndPreserveConfigurationFromRuntimeProfile() throws Exception {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(
                new MockEnvironment().withProperty("RUNNING_IN_DOCKER", "true")));

        ChatModel openRouterModel = router.createChatModel(runtimeProfile("OpenRouter", "openai/gpt-4o", "https://openrouter.ai/api/v1", "sk-router"));
        ChatModel anthropicModel = router.createChatModel(runtimeProfile("Anthropic", "claude-sonnet-4-20250514", "https://anthropic.example.com/v1", "sk-anthropic"));
        ChatModel googleModel = router.createChatModel(runtimeProfile("Google", "gemini-2.0-flash", "https://google.example.com/v1beta", "sk-google"));
        ChatModel deepseekModel = router.createChatModel(runtimeProfile("DeepSeek", "deepseek-v4-flash", "https://api.deepseek.com", "sk-deepseek"));
        ChatModel ollamaModel = router.createChatModel(runtimeProfile("Ollama", "llama3.1:8b", "http://localhost:11434", null));
        ChatModel lmStudioModel = router.createChatModel(runtimeProfile("LMStudio", "local-model", "http://localhost:1234", null));
        StreamingChatModel streamingModel = router.createStreamingChatModel(runtimeProfile("OpenAILike", "foo/bar-model", "https://compatible.example.com/v1", "sk-compatible"));

        assertInstanceOf(OpenAiChatModel.class, openRouterModel);
        assertInstanceOf(AnthropicChatModel.class, anthropicModel);
        assertInstanceOf(GoogleAiGeminiChatModel.class, googleModel);
        assertInstanceOf(OpenAiChatModel.class, deepseekModel);
        assertInstanceOf(OllamaChatModel.class, ollamaModel);
        assertEquals("https://openrouter.ai/api/v1", readNestedString(openRouterModel, "client", "baseUrl"));
        assertTrue(readNestedMap(openRouterModel, "client", "defaultHeaders").toString().contains("Authorization=Bearer sk-router"));
        assertEquals("https://anthropic.example.com/v1", readNestedString(anthropicModel, "client", "baseUrl"));
        assertEquals("sk-anthropic", readNestedString(anthropicModel, "client", "apiKey"));
        assertEquals("https://google.example.com/v1beta", readNestedString(googleModel, "geminiService", "baseUrl"));
        assertEquals("sk-google", readNestedString(googleModel, "geminiService", "apiKey"));
        assertEquals("https://api.deepseek.com", readNestedString(deepseekModel, "client", "baseUrl"));
        assertTrue(readNestedMap(deepseekModel, "client", "defaultHeaders").toString().contains("Authorization=Bearer sk-deepseek"));
        assertEquals("http://host.docker.internal:11434", readNestedString(ollamaModel, "client", "baseUrl"));
        assertEquals("http://host.docker.internal:1234/v1", readNestedString(lmStudioModel, "client", "baseUrl"));
        assertEquals("https://compatible.example.com/v1", readNestedString(streamingModel, "client", "baseUrl"));
    }

    @Test
    void shouldRejectNullRuntimeProfileWithBizException() {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(new MockEnvironment()));

        BizException exception = assertThrows(BizException.class, () -> router.createChatModel(null));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
        assertEquals("runtime profile is required", exception.getMessage());
    }

    @Test
    void shouldRejectMissingApiKeyWithoutPlaintextLeakage() {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(new MockEnvironment()));

        BizException exception = assertThrows(BizException.class,
                () -> router.createChatModel(runtimeProfile("OpenAI", "gpt-4o", "https://api.openai.com/v1", null)));

        assertEquals(ErrorCodes.CREDENTIAL_NOT_FOUND, exception.getCode());
        assertEquals("Missing api key", exception.getMessage());
        assertEquals("OpenAI", exception.getDetails().get("provider"));
    }

    /**
     * Gemini 2.5 Flash 在非推理调用中关闭 thinking，且同步/流式两条链路保持一致。
     */
    @Test
    void shouldDisableThinkingForGemini25FlashSyncAndStreamingModels() throws Exception {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(new MockEnvironment()));

        ChatModel flashModel = router.createChatModel(runtimeProfile("Google", "gemini-2.5-flash", "https://google.example.com/v1beta", "sk-google"));
        StreamingChatModel flashStreamingModel = router.createStreamingChatModel(runtimeProfile("Google", "gemini-2.5-flash-preview-05-20", "https://google.example.com/v1beta", "sk-google"));
        ChatModel proModel = router.createChatModel(runtimeProfile("Google", "gemini-2.5-pro", "https://google.example.com/v1beta", "sk-google"));

        assertInstanceOf(GoogleAiGeminiChatModel.class, flashModel);
        assertInstanceOf(GoogleAiGeminiStreamingChatModel.class, flashStreamingModel);
        assertEquals(0, readThinkingConfig(flashModel).thinkingBudget());
        assertEquals(0, readThinkingConfig(flashStreamingModel).thinkingBudget());
        assertNull(readThinkingConfig(proModel));
    }

    private ProviderRuntimeProfile runtimeProfile(String provider, String model, String baseUrl, String apiKey) {
        return ProviderRuntimeProfile.builder()
                .provider(provider)
                .model(model)
                .endpoint(ProviderEndpoint.builder()
                        .baseUrl(baseUrl)
                        .localRuntime("Ollama".equals(provider) || "LMStudio".equals(provider))
                        .openAiCompatible(!"Anthropic".equals(provider) && !"Google".equals(provider))
                        .build())
                .runtimeCredential(ProviderRuntimeCredential.builder()
                        .provider(provider)
                        .source(CredentialSource.LEGACY_COOKIE)
                        .credentialRefId("legacy:cookie")
                        .secretHint(apiKey == null ? null : "sk-...1234")
                        .apiKey(apiKey)
                        .build())
                .capability(ModelCapabilityProfile.builder()
                        .provider(provider)
                        .model(model)
                        .streaming(CapabilitySupport.SUPPORTED)
                        .toolCalling(CapabilitySupport.SUPPORTED)
                        .structuredOutput(CapabilitySupport.SUPPORTED)
                        .jsonMode(CapabilitySupport.SUPPORTED)
                        .reasoning(CapabilitySupport.SUPPORTED)
                        .contextWindow(128000)
                        .maxOutputTokens(16384)
                        .codingCapability(CodingCapability.builder()
                                .recommended(true)
                                .confidence(CapabilityConfidence.VERIFIED)
                                .rationale("适合编码")
                                .build())
                        .lifecycleStatus(ModelLifecycleStatus.AVAILABLE)
                        .capabilityConfidence(CapabilityConfidence.VERIFIED)
                        .capabilitySource(ModelCapabilitySource.STATIC_CATALOG)
                        .build())
                .build();
    }

    private String readNestedString(Object target, String firstField, String secondField) throws Exception {
        Object nested = readField(target, firstField);
        Object value = readField(nested, secondField);
        return value == null ? null : value.toString();
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> readNestedMap(Object target, String firstField, String secondField) throws Exception {
        Object nested = readField(target, firstField);
        return (Map<String, String>) readField(nested, secondField);
    }

    /**
     * 通过反射读取 LangChain4j 基类字段，验证 builder 传入的 Gemini thinking 配置。
     */
    private GeminiThinkingConfig readThinkingConfig(Object target) throws Exception {
        return (GeminiThinkingConfig) readField(target, "thinkingConfig");
    }

    private Object readField(Object target, String fieldName) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(fieldName);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException ignored) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(fieldName);
    }
}
