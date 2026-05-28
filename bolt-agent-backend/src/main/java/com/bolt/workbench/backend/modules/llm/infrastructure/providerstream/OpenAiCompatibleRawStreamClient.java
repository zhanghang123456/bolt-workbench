package com.bolt.workbench.backend.modules.llm.infrastructure.providerstream;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.modules.llm.application.LlmCallApplicationService;
import com.bolt.workbench.backend.modules.llm.domain.LlmExecutionOptions;
import com.bolt.workbench.backend.modules.llm.domain.LlmPrompt;
import com.bolt.workbench.backend.modules.llm.domain.LlmPromptMessage;
import com.bolt.workbench.backend.modules.model.domain.credential.ProviderRuntimeCredential;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderEndpoint;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import dev.langchain4j.agent.tool.ToolSpecification;
import dev.langchain4j.model.chat.request.json.JsonArraySchema;
import dev.langchain4j.model.chat.request.json.JsonBooleanSchema;
import dev.langchain4j.model.chat.request.json.JsonEnumSchema;
import dev.langchain4j.model.chat.request.json.JsonIntegerSchema;
import dev.langchain4j.model.chat.request.json.JsonNumberSchema;
import dev.langchain4j.model.chat.request.json.JsonObjectSchema;
import dev.langchain4j.model.chat.request.json.JsonSchemaElement;
import dev.langchain4j.model.chat.request.json.JsonStringSchema;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;

/**
 * DeepSeek/OpenAI-compatible raw SSE client，负责读取 provider data 行但不做业务事件解释。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OpenAiCompatibleRawStreamClient implements ProviderStreamClient {

    private static final String DEFAULT_DEEPSEEK_BASE_URL = "https://api.deepseek.com";

    private final WebClient.Builder webClientBuilder;
    @Value("${bolt.llm.debug.log-full-prompt:false}")
    private boolean logFullPrompt;

    @Override
    public Flux<ProviderStreamChunk> stream(LlmCallApplicationService.PreparedExecution preparedExecution) {
        ProviderRuntimeProfile runtimeProfile = requireRuntimeProfile(preparedExecution);
        String baseUrl = resolveBaseUrl(runtimeProfile);
        Map<String, Object> requestBody = toRequestBody(preparedExecution, runtimeProfile);
        logFullPromptIfEnabled(preparedExecution, runtimeProfile, requestBody);
        WebClient.RequestBodySpec request = webClientBuilder.clone()
                .baseUrl(baseUrl)
                .build()
                .post()
                .uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + requireApiKey(runtimeProfile));
        applyDefaultHeaders(request, runtimeProfile.getEndpoint());
        return request.body(BodyInserters.fromValue(requestBody))
                .retrieve()
                .bodyToFlux(String.class)
                .transform(this::toChunks);
    }

    /**
     * 将 WebClient 读到的 SSE 文本片段拆成 data chunk，兼容框架已剥离 `data:` 前缀后的纯 JSON 片段。
     */
    Flux<ProviderStreamChunk> toChunks(Flux<String> rawLines) {
        return rawLines.flatMapIterable(this::splitDataLines);
    }

    private List<ProviderStreamChunk> splitDataLines(String rawText) {
        List<ProviderStreamChunk> chunks = new ArrayList<>();
        if (rawText == null || rawText.isBlank()) {
            return chunks;
        }
        for (String line : rawText.split("\\R")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("data:")) {
                String data = trimmed.substring("data:".length()).trim();
                chunks.add("[DONE]".equals(data) ? ProviderStreamChunk.done() : ProviderStreamChunk.data(data));
                continue;
            }
            if (isDecodedProviderPayload(trimmed)) {
                chunks.add("[DONE]".equals(trimmed) ? ProviderStreamChunk.done() : ProviderStreamChunk.data(trimmed));
            }
        }
        return chunks;
    }

    /**
     * WebClient 在 text/event-stream 下可能直接交付 data 内容；只接受 provider JSON 或 [DONE]，避免把 ping 注释误当数据。
     */
    private boolean isDecodedProviderPayload(String value) {
        return "[DONE]".equals(value) || value.startsWith("{") || value.startsWith("[");
    }

    Map<String, Object> toRequestBody(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            ProviderRuntimeProfile runtimeProfile) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", runtimeProfile.getModel());
        body.put("stream", true);
        body.put("messages", toMessages(preparedExecution.getPrompt()));
        LlmExecutionOptions options = preparedExecution.getOptions();
        if (options != null) {
            putIfPresent(body, "temperature", options.getTemperature());
            putIfPresent(body, "max_tokens", options.getMaxTokens());
            putIfPresent(body, "max_completion_tokens", options.getMaxCompletionTokens());
            List<Map<String, Object>> tools = toTools(options.getToolSpecifications());
            if (!tools.isEmpty()) {
                body.put("tools", tools);
            }
        }
        return body;
    }

    /**
     * 将 LangChain4j ToolSpecification 转成 OpenAI-compatible `tools` 请求体，raw SSE 路径不能丢 native tool。
     */
    private List<Map<String, Object>> toTools(List<ToolSpecification> toolSpecifications) {
        if (toolSpecifications == null || toolSpecifications.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> tools = new ArrayList<>(toolSpecifications.size());
        for (ToolSpecification specification : toolSpecifications) {
            if (specification == null || specification.name() == null || specification.name().isBlank()) {
                continue;
            }
            Map<String, Object> function = new LinkedHashMap<>();
            function.put("name", specification.name());
            putIfPresent(function, "description", specification.description());
            function.put("parameters", toJsonSchema(specification.parameters()));

            Map<String, Object> tool = new LinkedHashMap<>();
            tool.put("type", "function");
            tool.put("function", function);
            tools.add(tool);
        }
        return tools;
    }

    private Map<String, Object> toJsonSchema(JsonObjectSchema schema) {
        Map<String, Object> value = new LinkedHashMap<>();
        value.put("type", "object");
        if (schema == null) {
            value.put("properties", Map.of());
            return value;
        }
        putIfPresent(value, "description", schema.description());
        Map<String, Object> properties = new LinkedHashMap<>();
        if (schema.properties() != null) {
            schema.properties().forEach((name, element) -> properties.put(name, toJsonSchemaElement(element)));
        }
        value.put("properties", properties);
        if (schema.required() != null && !schema.required().isEmpty()) {
            value.put("required", schema.required());
        }
        putIfPresent(value, "additionalProperties", schema.additionalProperties());
        if (schema.definitions() != null && !schema.definitions().isEmpty()) {
            Map<String, Object> definitions = new LinkedHashMap<>();
            schema.definitions().forEach((name, element) -> definitions.put(name, toJsonSchemaElement(element)));
            value.put("$defs", definitions);
        }
        return value;
    }

    private Map<String, Object> toJsonSchemaElement(JsonSchemaElement element) {
        Map<String, Object> value = new LinkedHashMap<>();
        if (element instanceof JsonObjectSchema objectSchema) {
            return toJsonSchema(objectSchema);
        }
        if (element instanceof JsonStringSchema stringSchema) {
            value.put("type", "string");
            putIfPresent(value, "description", stringSchema.description());
            return value;
        }
        if (element instanceof JsonEnumSchema enumSchema) {
            value.put("type", "string");
            value.put("enum", enumSchema.enumValues());
            putIfPresent(value, "description", enumSchema.description());
            return value;
        }
        if (element instanceof JsonIntegerSchema integerSchema) {
            value.put("type", "integer");
            putIfPresent(value, "description", integerSchema.description());
            return value;
        }
        if (element instanceof JsonNumberSchema numberSchema) {
            value.put("type", "number");
            putIfPresent(value, "description", numberSchema.description());
            return value;
        }
        if (element instanceof JsonBooleanSchema booleanSchema) {
            value.put("type", "boolean");
            putIfPresent(value, "description", booleanSchema.description());
            return value;
        }
        if (element instanceof JsonArraySchema arraySchema) {
            value.put("type", "array");
            putIfPresent(value, "description", arraySchema.description());
            if (arraySchema.items() != null) {
                value.put("items", toJsonSchemaElement(arraySchema.items()));
            }
            return value;
        }
        putIfPresent(value, "description", element == null ? null : element.description());
        return value;
    }

    private List<Map<String, String>> toMessages(LlmPrompt prompt) {
        List<Map<String, String>> messages = new ArrayList<>();
        if (prompt != null && prompt.getSystem() != null && !prompt.getSystem().isBlank()) {
            messages.add(Map.of("role", "system", "content", prompt.getSystem()));
        }
        if (prompt != null && prompt.getMessages() != null) {
            for (LlmPromptMessage message : prompt.getMessages()) {
                if (message == null || message.getContent() == null || message.getContent().isBlank()) {
                    continue;
                }
                messages.add(Map.of(
                        "role", message.getRole() == null ? "user" : message.getRole().name().toLowerCase(Locale.ROOT),
                        "content", message.getContent()));
            }
        }
        return messages;
    }

    /**
     * raw SSE 分支绕过 LangChain4j mapper，因此在这里补齐真实 provider 请求前的完整 prompt 日志。
     */
    private void logFullPromptIfEnabled(
            LlmCallApplicationService.PreparedExecution preparedExecution,
            ProviderRuntimeProfile runtimeProfile,
            Map<String, Object> requestBody) {
        if (!logFullPrompt || !log.isInfoEnabled()) {
            return;
        }
        LlmPrompt prompt = preparedExecution == null ? null : preparedExecution.getPrompt();
        log.info(
                "LLM raw stream full prompt debug provider={} model={} messageCount={} toolCount={}{}",
                runtimeProfile == null ? null : runtimeProfile.getProvider(),
                runtimeProfile == null ? null : runtimeProfile.getModel(),
                requestBody == null || requestBody.get("messages") == null ? 0 : ((List<?>) requestBody.get("messages")).size(),
                requestBody == null || requestBody.get("tools") == null ? 0 : ((List<?>) requestBody.get("tools")).size(),
                formatPrompt(prompt));
    }

    /**
     * 按 system/user/assistant 分段打印 raw stream prompt，便于核对最终发给 provider 的内容。
     */
    private String formatPrompt(LlmPrompt prompt) {
        StringBuilder builder = new StringBuilder();
        builder.append(System.lineSeparator()).append("===== BEGIN LLM RAW STREAM FULL PROMPT =====");
        if (prompt == null) {
            builder.append(System.lineSeparator()).append("(empty prompt)");
            return builder.append(System.lineSeparator()).append("===== END LLM RAW STREAM FULL PROMPT =====").toString();
        }
        if (prompt.getSystem() != null && !prompt.getSystem().isBlank()) {
            appendPromptSection(builder, "system", prompt.getSystem());
        }
        if (prompt.getMessages() != null) {
            for (int index = 0; index < prompt.getMessages().size(); index++) {
                LlmPromptMessage message = prompt.getMessages().get(index);
                if (message == null) {
                    continue;
                }
                String role = message.getRole() == null ? "user" : message.getRole().name().toLowerCase(Locale.ROOT);
                appendPromptSection(builder, role + " #" + (index + 1), message.getContent());
            }
        }
        return builder.append(System.lineSeparator()).append("===== END LLM RAW STREAM FULL PROMPT =====").toString();
    }

    /**
     * prompt 日志保留原始换行，避免工具约束文本被折叠后难以检索。
     */
    private void appendPromptSection(StringBuilder builder, String title, String content) {
        builder.append(System.lineSeparator())
                .append("----- ")
                .append(title)
                .append(" -----")
                .append(System.lineSeparator())
                .append(content == null ? "" : content);
    }

    private ProviderRuntimeProfile requireRuntimeProfile(LlmCallApplicationService.PreparedExecution preparedExecution) {
        ProviderRuntimeProfile runtimeProfile = preparedExecution == null || preparedExecution.getBridge() == null
                ? null
                : preparedExecution.getBridge().getRuntimeProfile();
        if (runtimeProfile == null) {
            throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider runtime profile is required for raw SSE stream");
        }
        return runtimeProfile;
    }

    private String resolveBaseUrl(ProviderRuntimeProfile runtimeProfile) {
        ProviderEndpoint endpoint = runtimeProfile.getEndpoint();
        if (endpoint != null && endpoint.hasBaseUrl()) {
            return trimTrailingSlash(endpoint.getBaseUrl());
        }
        if ("Deepseek".equalsIgnoreCase(runtimeProfile.getProvider())) {
            return DEFAULT_DEEPSEEK_BASE_URL;
        }
        throw new BizException(ErrorCodes.INVALID_PROVIDER, "Provider endpoint baseUrl is required for raw SSE stream");
    }

    private String requireApiKey(ProviderRuntimeProfile runtimeProfile) {
        ProviderRuntimeCredential credential = runtimeProfile.getRuntimeCredential();
        if (credential == null || !credential.hasApiKey()) {
            throw new BizException(ErrorCodes.CREDENTIAL_NOT_FOUND, "Provider API key is required for raw SSE stream");
        }
        return credential.getApiKey();
    }

    private void applyDefaultHeaders(WebClient.RequestBodySpec request, ProviderEndpoint endpoint) {
        if (endpoint == null || endpoint.getDefaultHeaders() == null) {
            return;
        }
        endpoint.getDefaultHeaders().forEach(request::header);
    }

    private void putIfPresent(Map<String, Object> body, String key, Object value) {
        if (value != null) {
            body.put(key, value);
        }
    }

    private String trimTrailingSlash(String baseUrl) {
        return baseUrl == null ? null : baseUrl.replaceAll("/+$", "");
    }
}
