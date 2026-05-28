package com.bolt.workbench.backend.modules.llm.infrastructure.providerstream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;

class OpenAiCompatibleRawStreamClientTest {

    /**
     * raw client 只提取 SSE data 行，并把 [DONE] 标记为 provider stream 结束。
     */
    @Test
    void shouldSplitSseDataLinesIntoProviderChunks() {
        OpenAiCompatibleRawStreamClient client = new OpenAiCompatibleRawStreamClient(WebClient.builder());

        List<ProviderStreamChunk> chunks = client.toChunks(Flux.just("""
                : ping
                data: {"choices":[{"delta":{"content":"hi"}}]}

                data: [DONE]
                """)).collectList().block();

        assertEquals(2, chunks.size());
        assertEquals("{\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}", chunks.get(0).getData());
        assertTrue(chunks.get(1).isDone());
    }

    /**
     * WebClient 的 SSE 解码器可能已经剥离 data 前缀；此时纯 JSON chunk 仍应进入 normalizer。
     */
    @Test
    void shouldAcceptDecodedJsonChunksWithoutDataPrefix() {
        OpenAiCompatibleRawStreamClient client = new OpenAiCompatibleRawStreamClient(WebClient.builder());

        List<ProviderStreamChunk> chunks = client.toChunks(Flux.just(
                "{\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}",
                "[DONE]")).collectList().block();

        assertEquals(2, chunks.size());
        assertEquals("{\"choices\":[{\"delta\":{\"content\":\"hi\"}}]}", chunks.get(0).getData());
        assertTrue(chunks.get(1).isDone());
    }

    /**
     * raw SSE 路径绕过 LangChain4j request mapper，因此必须自己把 native tools 映射进 provider 请求体。
     */
    @Test
    @SuppressWarnings("unchecked")
    void shouldIncludeNativeToolSpecificationsInRequestBody() {
        OpenAiCompatibleRawStreamClient client = new OpenAiCompatibleRawStreamClient(WebClient.builder());
        ToolSpecification writeFile = ToolSpecification.builder()
                .name("project_write_file")
                .description("write")
                .parameters(JsonObjectSchema.builder()
                        .description("Create file")
                        .addStringProperty("filePath", "path")
                        .addEnumProperty("operation", List.of("write"), "operation")
                        .required("filePath", "operation")
                        .additionalProperties(false)
                        .build())
                .build();
        LlmCallApplicationService.PreparedExecution preparedExecution = LlmCallApplicationService.PreparedExecution.builder()
                .prompt(LlmPrompt.singleUserMessage("system", "write a file"))
                .options(LlmExecutionOptions.builder()
                        .streamOutput(true)
                        .toolSpecifications(List.of(writeFile))
                        .build())
                .build();
        ProviderRuntimeProfile runtimeProfile = ProviderRuntimeProfile.builder()
                .model("deepseek-chat")
                .build();

        Map<String, Object> body = client.toRequestBody(preparedExecution, runtimeProfile);

        List<Map<String, Object>> tools = (List<Map<String, Object>>) body.get("tools");
        assertEquals(1, tools.size());
        Map<String, Object> function = (Map<String, Object>) tools.getFirst().get("function");
        assertEquals("project_write_file", function.get("name"));
        Map<String, Object> parameters = (Map<String, Object>) function.get("parameters");
        assertEquals("object", parameters.get("type"));
        assertEquals(false, parameters.get("additionalProperties"));
        Map<String, Object> properties = (Map<String, Object>) parameters.get("properties");
        assertTrue(properties.containsKey("filePath"));
        assertEquals(List.of("write"), ((Map<String, Object>) properties.get("operation")).get("enum"));
    }
}
