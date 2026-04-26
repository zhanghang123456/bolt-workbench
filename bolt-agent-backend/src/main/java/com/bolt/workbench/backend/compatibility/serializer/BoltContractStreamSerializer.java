package com.bolt.workbench.backend.compatibility.serializer;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.compatibility.dto.stream.AnnotationEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.DoneEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.ErrorEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.ToolResultEventDto;
import com.bolt.workbench.backend.compatibility.dto.stream.UsageEventDto;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class BoltContractStreamSerializer implements StreamEventSerializer {

    private final ObjectMapper objectMapper;

    @Override
    public String serialize(StreamEventDto event) {
        try {
            return switch (event) {
                case TokenEventDto tokenEventDto ->
                        protocolLine("0", tokenEventDto.getToken());
                case ProgressEventDto progressEventDto ->
                        protocolLine("2", java.util.List.of(Map.of(
                                "type", "progress",
                                "label", progressEventDto.getStage(),
                                "status", progressEventDto.getProgress() != null && progressEventDto.getProgress() >= 100
                                        ? "complete"
                                        : "in-progress",
                                "order", defaultNumber(progressEventDto.getProgress()),
                                "message", progressEventDto.getMessage())));
                case AnnotationEventDto annotationEventDto ->
                        protocolLine("8", java.util.List.of(buildAnnotationPayload(annotationEventDto)));
                case UsageEventDto usageEventDto ->
                        protocolLine("8", java.util.List.of(Map.of(
                                "type", "usage",
                                "value", Map.of(
                                        "completionTokens", defaultNumber(usageEventDto.getOutputTokens()),
                                        "promptTokens", defaultNumber(usageEventDto.getInputTokens()),
                                        "totalTokens", defaultNumber(usageEventDto.getTotalTokens())))));
                case ToolResultEventDto toolResultEventDto ->
                        protocolLine("a", Map.of(
                                "toolCallId", toolResultEventDto.getToolCallId(),
                                "result", toolResultEventDto.getResult()));
                case ErrorEventDto errorEventDto ->
                        protocolLine("3", errorEventDto.getMessage());
                case DoneEventDto doneEventDto ->
                        protocolLine("d", Map.of(
                                "finishReason", defaultFinishReason(doneEventDto.getFinishReason()),
                                "usage", Map.of(
                                        "promptTokens", 0,
                                        "completionTokens", 0)));
                default ->
                        protocolLine("2", java.util.List.of(event));
            };
        } catch (JsonProcessingException exception) {
            throw new BizException(
                    ErrorCodes.STREAM_SERIALIZATION_ERROR,
                    "Failed to serialize stream event",
                    java.util.Map.of("eventType", event.getEventType()),
                    exception);
        }
    }

    private Map<String, Object> buildAnnotationPayload(AnnotationEventDto event) {
        Map<String, Object> annotation = new LinkedHashMap<>();
        annotation.put("type", event.getAnnotationType());
        if (event.getPayload() != null) {
            annotation.putAll(event.getPayload());
        }
        return annotation;
    }

    private int defaultNumber(Integer value) {
        return value == null ? 0 : value;
    }

    private String defaultFinishReason(String finishReason) {
        return (finishReason == null || finishReason.isBlank()) ? "stop" : finishReason;
    }

    private String protocolLine(String prefix, Object value) throws JsonProcessingException {
        return prefix + ":" + objectMapper.writeValueAsString(value) + "\n";
    }
}
