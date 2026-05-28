package com.bolt.workbench.backend.modules.llm.infrastructure.providerstream;

import com.bolt.workbench.backend.modules.llm.domain.stream.LlmStreamEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.reactivestreams.Publisher;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

/**
 * DeepSeek raw SSE normalizer：识别 C-Provider 字段并归一化为内部 LlmStreamEvent。
 */
@Component
@RequiredArgsConstructor
public class DeepseekStreamNormalizer {

    private final ObjectMapper objectMapper;

    /**
     * [DONE] 只代表 provider stream 结束，不在这里映射为业务 run.completed。
     */
    public Flux<LlmStreamEvent> normalize(Publisher<ProviderStreamChunk> chunks) {
        Map<Integer, ToolCallState> toolCalls = new LinkedHashMap<>();
        return Flux.from(chunks).concatMap(chunk -> normalizeChunk(chunk, toolCalls));
    }

    private Flux<LlmStreamEvent> normalizeChunk(ProviderStreamChunk chunk, Map<Integer, ToolCallState> toolCalls) {
        if (chunk == null || chunk.isDone()) {
            return Flux.empty();
        }
        if (chunk.error()) {
            return Flux.just(LlmStreamEvent.error(chunk.getErrorCode(), chunk.getErrorMessage()));
        }
        try {
            return normalizeJson(objectMapper.readTree(chunk.getData()), toolCalls);
        } catch (Exception exception) {
            return Flux.just(LlmStreamEvent.error("PROVIDER_STREAM_PARSE_ERROR", "Failed to parse provider stream chunk"));
        }
    }

    private Flux<LlmStreamEvent> normalizeJson(JsonNode root, Map<Integer, ToolCallState> toolCalls) {
        JsonNode choices = root.path("choices");
        if (!choices.isArray() || choices.isEmpty()) {
            return Flux.empty();
        }
        return Flux.fromIterable(choices)
                .concatMap(choice -> normalizeChoice(choice, toolCalls));
    }

    private Flux<LlmStreamEvent> normalizeChoice(JsonNode choice, Map<Integer, ToolCallState> toolCalls) {
        java.util.List<LlmStreamEvent> events = new java.util.ArrayList<>();
        JsonNode delta = choice.path("delta");
        addTextEvent(events, LlmStreamEvent.Type.TEXT_DELTA, delta.path("content").asText(null));
        addTextEvent(events, LlmStreamEvent.Type.REASONING_DELTA, delta.path("reasoning_content").asText(null));
        normalizeToolCalls(delta.path("tool_calls"), toolCalls, events);
        String finishReason = choice.path("finish_reason").asText(null);
        if (finishReason != null && !finishReason.isBlank()) {
            if ("tool_calls".equals(finishReason)) {
                toolCalls.values().forEach(state -> events.add(LlmStreamEvent.builder()
                        .type(LlmStreamEvent.Type.TOOL_CALL_COMPLETED)
                        .toolCallId(state.toolCallId())
                        .toolCallIndex(state.index())
                        .toolName(state.toolName())
                        .build()));
            }
            events.add(LlmStreamEvent.finish(finishReason));
        }
        return Flux.fromIterable(events);
    }

    private void addTextEvent(java.util.List<LlmStreamEvent> events, LlmStreamEvent.Type type, String value) {
        if (value == null || value.isEmpty()) {
            return;
        }
        events.add(LlmStreamEvent.builder().type(type).delta(value).build());
    }

    private void normalizeToolCalls(
            JsonNode toolCallNodes,
            Map<Integer, ToolCallState> toolCalls,
            java.util.List<LlmStreamEvent> events) {
        if (!toolCallNodes.isArray()) {
            return;
        }
        for (JsonNode toolCallNode : toolCallNodes) {
            int index = toolCallNode.path("index").asInt(0);
            String id = toolCallNode.path("id").asText(null);
            String name = toolCallNode.path("function").path("name").asText(null);
            String argumentsDelta = toolCallNode.path("function").path("arguments").asText(null);
            ToolCallState previous = toolCalls.get(index);
            ToolCallState current = new ToolCallState(
                    index,
                    firstNonBlank(id, previous == null ? null : previous.toolCallId(), "tool-call-" + index),
                    firstNonBlank(name, previous == null ? null : previous.toolName()));
            boolean newlyVisible = previous == null && (id != null || name != null);
            toolCalls.put(index, current);
            if (newlyVisible) {
                events.add(LlmStreamEvent.builder()
                        .type(LlmStreamEvent.Type.TOOL_CALL_STARTED)
                        .toolCallId(current.toolCallId())
                        .toolCallIndex(index)
                        .toolName(current.toolName())
                        .build());
            }
            if (argumentsDelta != null && !argumentsDelta.isEmpty()) {
                events.add(LlmStreamEvent.builder()
                        .type(LlmStreamEvent.Type.TOOL_CALL_ARGUMENTS_DELTA)
                        .toolCallId(current.toolCallId())
                        .toolCallIndex(index)
                        .toolName(current.toolName())
                        .argumentsDelta(argumentsDelta)
                        .build());
            }
        }
    }

    private String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private record ToolCallState(int index, String toolCallId, String toolName) {
    }
}
