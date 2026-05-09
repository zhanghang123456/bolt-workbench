package com.bolt.workbench.backend.modules.model.infrastructure.langchain4j;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.bolt.workbench.backend.modules.model.infrastructure.provider.LocalRuntimeUrlResolver;
import dev.langchain4j.model.anthropic.AnthropicChatModel;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.StreamingChatModel;
import dev.langchain4j.model.googleai.GoogleAiGeminiChatModel;
import dev.langchain4j.model.ollama.OllamaChatModel;
import dev.langchain4j.model.openai.OpenAiChatModel;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.lang.reflect.Field;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderModelFactoryRouterTest {

    @Test
    void shouldRouteProvidersAndPreserveConfiguration() throws Exception {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(
                new MockEnvironment().withProperty("RUNNING_IN_DOCKER", "true")));

        ChatModel openRouterModel = router.createChatModel(
                new ModelSelection("OpenRouter", "openai/gpt-4o"),
                ProviderCredentialContext.builder().providerName("OpenRouter").apiKey("sk-router").build());
        ChatModel anthropicModel = router.createChatModel(
                new ModelSelection("Anthropic", "claude-sonnet-4-20250514"),
                ProviderCredentialContext.builder()
                        .providerName("Anthropic")
                        .apiKey("sk-anthropic")
                        .baseUrl("https://anthropic.example.com/v1")
                        .build());
        ChatModel googleModel = router.createChatModel(
                new ModelSelection("Google", "gemini-2.0-flash"),
                ProviderCredentialContext.builder()
                        .providerName("Google")
                        .apiKey("sk-google")
                        .baseUrl("https://google.example.com/v1beta")
                        .build());
        ChatModel ollamaModel = router.createChatModel(
                new ModelSelection("Ollama", "llama3.1:8b"),
                ProviderCredentialContext.builder()
                        .providerName("Ollama")
                        .baseUrl("http://localhost:11434")
                        .build());
        ChatModel lmStudioModel = router.createChatModel(
                new ModelSelection("LMStudio", "local-model"),
                ProviderCredentialContext.builder()
                        .providerName("LMStudio")
                        .baseUrl("http://localhost:1234")
                        .build());
        StreamingChatModel streamingModel = router.createStreamingChatModel(
                new ModelSelection("OpenAILike", "foo/bar-model"),
                ProviderCredentialContext.builder()
                        .providerName("OpenAILike")
                        .apiKey("sk-compatible")
                        .baseUrl("https://compatible.example.com/v1")
                        .build());

        assertInstanceOf(OpenAiChatModel.class, openRouterModel);
        assertInstanceOf(AnthropicChatModel.class, anthropicModel);
        assertInstanceOf(GoogleAiGeminiChatModel.class, googleModel);
        assertInstanceOf(OllamaChatModel.class, ollamaModel);
        assertEquals("https://openrouter.ai/api/v1", readNestedString(openRouterModel, "client", "baseUrl"));
        assertTrue(readNestedMap(openRouterModel, "client", "defaultHeaders").toString().contains("Authorization=Bearer sk-router"));
        assertEquals("https://anthropic.example.com/v1", readNestedString(anthropicModel, "client", "baseUrl"));
        assertEquals("sk-anthropic", readNestedString(anthropicModel, "client", "apiKey"));
        assertEquals("https://google.example.com/v1beta", readNestedString(googleModel, "geminiService", "baseUrl"));
        assertEquals("sk-google", readNestedString(googleModel, "geminiService", "apiKey"));
        assertEquals("http://host.docker.internal:11434", readNestedString(ollamaModel, "client", "baseUrl"));
        assertEquals("http://host.docker.internal:1234/v1", readNestedString(lmStudioModel, "client", "baseUrl"));
        assertEquals("https://compatible.example.com/v1", readNestedString(streamingModel, "client", "baseUrl"));
    }

    @Test
    void shouldRejectNullSelectionWithBizException() {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(new MockEnvironment()));

        BizException exception = assertThrows(BizException.class, () -> router.createChatModel(null, null));

        assertEquals(ErrorCodes.INVALID_REQUEST, exception.getCode());
        assertEquals("model selection is required", exception.getMessage());
    }

    @Test
    void shouldRejectMissingApiKeyWithoutMapOfNpe() {
        ProviderModelFactoryRouter router = new ProviderModelFactoryRouter(new LocalRuntimeUrlResolver(new MockEnvironment()));

        BizException exception = assertThrows(BizException.class,
                () -> router.createChatModel(new ModelSelection("OpenAI", "gpt-4o"), null));

        assertEquals(ErrorCodes.CREDENTIAL_NOT_FOUND, exception.getCode());
        assertEquals("Missing api key", exception.getMessage());
        assertEquals("OpenAI", exception.getDetails().get("provider"));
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
