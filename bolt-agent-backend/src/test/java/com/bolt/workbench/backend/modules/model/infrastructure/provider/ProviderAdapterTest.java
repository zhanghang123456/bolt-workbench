package com.bolt.workbench.backend.modules.model.infrastructure.provider;

import com.bolt.workbench.backend.modules.model.infrastructure.credential.ProviderCredentialContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ProviderAdapterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void shouldMapOpenAiDynamicModels() throws Exception {
        try (TestServer server = new TestServer("/v1/models", "{\"data\":[{\"object\":\"model\",\"id\":\"gpt-4.1\",\"context_length\":128000}]}")) {
            OpenAiProviderAdapter adapter = new OpenAiProviderAdapter(objectMapper);

            List<?> models = adapter.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("OpenAI")
                    .apiKey("sk-test")
                    .baseUrl(server.baseUrl() + "/v1")
                    .build(), false);

            assertEquals(1, models.size());
            assertTrue(models.getFirst().toString().contains("gpt-4.1"));
        }
    }

    @Test
    void shouldMapAnthropicDynamicModels() throws Exception {
        try (TestServer server = new TestServer(
                "/v1/models",
                "{\"data\":[{\"type\":\"model\",\"id\":\"claude-sonnet-4-20250514\",\"display_name\":\"Claude Sonnet 4\",\"max_tokens\":200000}]}")) {
            AnthropicProviderAdapter adapter = new AnthropicProviderAdapter(objectMapper);

            var models = adapter.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("Anthropic")
                    .apiKey("sk-test")
                    .baseUrl(server.baseUrl() + "/v1")
                    .build(), false);

            assertEquals(1, models.size());
            assertEquals("claude-sonnet-4-20250514", models.getFirst().getName());
        }
    }

    @Test
    void shouldMapGoogleDynamicModels() throws Exception {
        try (TestServer server = new TestServer(
                "/v1beta/models",
                "{\"models\":[{\"name\":\"models/gemini-2.0-flash\",\"displayName\":\"Gemini 2.0 Flash\",\"inputTokenLimit\":1000000,\"outputTokenLimit\":8192}]}")) {
            GoogleProviderAdapter adapter = new GoogleProviderAdapter(objectMapper);

            var models = adapter.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("Google")
                    .apiKey("sk-test")
                    .baseUrl(server.baseUrl() + "/v1beta")
                    .build(), false);

            assertEquals(1, models.size());
            assertEquals("gemini-2.0-flash", models.getFirst().getName());
        }
    }

    @Test
    void shouldMapOpenRouterDynamicModels() throws Exception {
        try (TestServer server = new TestServer(
                "/api/v1/models",
                "{\"data\":[{\"name\":\"GPT-4o Mini\",\"id\":\"openai/gpt-4o-mini\",\"context_length\":128000,\"pricing\":{\"prompt\":0.000001,\"completion\":0.000002}}]}")) {
            OpenRouterProviderAdapter adapter = new OpenRouterProviderAdapter(objectMapper);

            var models = adapter.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("OpenRouter")
                    .baseUrl(server.baseUrl() + "/api/v1")
                    .build(), false);

            assertEquals(1, models.size());
            assertTrue(models.getFirst().getLabel().contains("in:$1.00"));
        }
    }

    /**
     * 验证 DeepSeek `/models` 响应只补充静态目录外的动态模型，避免重复展示。
     */
    @Test
    void shouldMapDeepseekDynamicModels() throws Exception {
        try (TestServer server = new TestServer(
                "/models",
                "{\"object\":\"list\",\"data\":[{\"id\":\"deepseek-v4-pro\",\"object\":\"model\"},{\"id\":\"deepseek-coder\",\"object\":\"model\"}]}")) {
            DeepseekProviderAdapter adapter = new DeepseekProviderAdapter(objectMapper);

            var models = adapter.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("Deepseek")
                    .apiKey("sk-test")
                    .baseUrl(server.baseUrl())
                    .build(), false);

            assertEquals(1, models.size());
            assertEquals("deepseek-coder", models.getFirst().getName());
        }
    }

    @Test
    void shouldMapOllamaAndLmStudioDynamicModels() throws Exception {
        try (TestServer ollamaServer = new TestServer(
                "/api/tags",
                "{\"models\":[{\"name\":\"llama3.1:8b\",\"details\":{\"parameter_size\":\"8B\"}}]}");
             TestServer lmStudioServer = new TestServer(
                     "/v1/models",
                     "{\"data\":[{\"id\":\"local-model\"}]}")) {
            LocalRuntimeUrlResolver resolver = new LocalRuntimeUrlResolver(new MockEnvironment());
            OllamaProviderAdapter ollama = new OllamaProviderAdapter(objectMapper, resolver);
            LmStudioProviderAdapter lmStudio = new LmStudioProviderAdapter(objectMapper, resolver);

            var ollamaModels = ollama.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("Ollama")
                    .baseUrl(ollamaServer.baseUrl())
                    .build(), false);
            var lmStudioModels = lmStudio.fetchDynamicModels(ProviderCredentialContext.builder()
                    .providerName("LMStudio")
                    .baseUrl(lmStudioServer.baseUrl())
                    .build(), false);

            assertEquals("llama3.1:8b", ollamaModels.getFirst().getName());
            assertEquals("local-model", lmStudioModels.getFirst().getName());
        }
    }

    @Test
    void shouldFallbackOpenAiLikeToLegacyModelsSettingAndRewriteDockerUrl() {
        // OpenAI-like 目录回退只依赖后端透传的 raw settings，本地地址改写仍由 LocalRuntimeUrlResolver 负责。
        MockEnvironment environment = new MockEnvironment().withProperty("RUNNING_IN_DOCKER", "true");
        OpenAiCompatibleProviderAdapter adapter = new OpenAiCompatibleProviderAdapter(objectMapper);
        LocalRuntimeUrlResolver resolver = new LocalRuntimeUrlResolver(environment);

        var models = adapter.fetchDynamicModels(ProviderCredentialContext.builder()
                .providerName("OpenAILike")
                .rawSettings(Map.of("openAiLikeApiModels", "foo/bar-model:16000"))
                .build(), false);

        assertEquals(1, models.size());
        assertEquals("foo/bar-model", models.getFirst().getName());
        assertEquals("http://host.docker.internal:11434", resolver.resolve("http://localhost:11434"));
    }

    private static class TestServer implements AutoCloseable {
        private final HttpServer server;

        TestServer(String path, String body) throws IOException {
            this.server = HttpServer.create(new InetSocketAddress(0), 0);
            this.server.createContext(path, new StaticResponseHandler(body));
            this.server.start();
        }

        String baseUrl() {
            return "http://localhost:" + server.getAddress().getPort();
        }

        @Override
        public void close() {
            server.stop(0);
        }
    }

    private record StaticResponseHandler(String body) implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream outputStream = exchange.getResponseBody()) {
                outputStream.write(bytes);
            }
        }
    }
}
