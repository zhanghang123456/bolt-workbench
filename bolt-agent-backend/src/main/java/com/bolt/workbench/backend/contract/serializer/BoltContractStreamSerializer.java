package com.bolt.workbench.backend.contract.serializer;

import com.bolt.workbench.backend.common.constants.ErrorCodes;
import com.bolt.workbench.backend.common.exception.BizException;
import com.bolt.workbench.backend.contract.dto.stream.AnnotationEventDto;
import com.bolt.workbench.backend.contract.dto.stream.DoneEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ErrorEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProgressEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.contract.dto.stream.TokenEventDto;
import com.bolt.workbench.backend.contract.dto.stream.ToolResultEventDto;
import com.bolt.workbench.backend.contract.dto.stream.UsageEventDto;
import com.bolt.workbench.backend.modules.model.infrastructure.credential.CredentialRedactor;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import static com.bolt.workbench.backend.common.exception.BizGuards.details;

@Component
@RequiredArgsConstructor
public class BoltContractStreamSerializer implements StreamEventSerializer {

    private final ObjectMapper objectMapper;
    private final CredentialRedactor credentialRedactor;

    @Override
    public String serialize(StreamEventDto event) {
        try {
            return switch (event) {
                case TokenEventDto tokenEventDto ->
                        protocolLine("0", tokenEventDto.getToken());
                case ProgressEventDto progressEventDto ->
                        protocolLine("2", java.util.List.of(buildProgressPayload(progressEventDto)));
                case AnnotationEventDto annotationEventDto ->
                        protocolLine("8", java.util.List.of(buildAnnotationPayload(annotationEventDto)));
                case ProjectActionEventDto projectActionEventDto ->
                        protocolLine("2", java.util.List.of(buildProjectActionPayload(projectActionEventDto)));
                case UsageEventDto usageEventDto ->
                        protocolLine("8", java.util.List.of(Map.of(
                                "type", "usage",
                                "value", Map.of(
                                        "completionTokens", defaultNumber(usageEventDto.getOutputTokens()),
                                        "promptTokens", defaultNumber(usageEventDto.getInputTokens()),
                                        "totalTokens", defaultNumber(usageEventDto.getTotalTokens())))));
                case ToolResultEventDto toolResultEventDto ->
                        protocolLine("a", details(
                                "toolCallId", toolResultEventDto.getToolCallId(),
                                "result", credentialRedactor.sanitize(toolResultEventDto.getResult())));
                case ErrorEventDto errorEventDto ->
                        protocolLine("3", credentialRedactor.redact(errorEventDto.getMessage()));
                case DoneEventDto doneEventDto ->
                        protocolLine("d", Map.of(
                                "finishReason", defaultFinishReason(doneEventDto.getFinishReason()),
                                "usage", Map.of(
                                        "promptTokens", defaultNumber(doneEventDto.getPromptTokens()),
                                        "completionTokens", defaultNumber(doneEventDto.getCompletionTokens()),
                                        "totalTokens", defaultNumber(doneEventDto.getTotalTokens()))));
                default ->
                        protocolLine("2", java.util.List.of(credentialRedactor.sanitize(event)));
            };
        } catch (JsonProcessingException exception) {
            throw new BizException(
                    ErrorCodes.STREAM_SERIALIZATION_ERROR,
                    "Failed to serialize stream event",
                    details("eventType", event == null ? null : event.getEventType()),
                    exception);
        }
    }

    private Map<String, Object> buildProgressPayload(ProgressEventDto event) {
        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("type", "progress");
        progress.put("label", event.getStage());
        progress.put("status", defaultProgressStatus(event.getStatus()));
        progress.put("order", defaultNumber(event.getOrder()));
        progress.put("message", credentialRedactor.redact(event.getMessage()));
        return progress;
    }

    private Map<String, Object> buildAnnotationPayload(AnnotationEventDto event) {
        Map<String, Object> annotation = new LinkedHashMap<>();
        annotation.put("type", event.getAnnotationType());
        if (event.getPayload() != null) {
            annotation.putAll(credentialRedactor.sanitizeMap(event.getPayload()));
        }
        return annotation;
    }

    /**
     * 按 ProjectAction v1 契约构造 `2:` data part payload，仅包含冻结的最小字段。
     * 在序列化前必须调用 CredentialRedactor.sanitize 清洗嵌入凭证，避免泄露。
     */
    private Map<String, Object> buildProjectActionPayload(ProjectActionEventDto event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", ProjectActionEventDto.TYPE);
        payload.put("version", ProjectActionEventDto.VERSION);
        payload.put("runId", event.getRunId());
        payload.put("artifactId", event.getArtifactId());
        payload.put("actionId", event.getActionId());
        payload.put("sequence", event.getSequence());
        payload.put("event", event.getEvent());
        Map<String, Object> sanitized = credentialRedactor.sanitizeMap(event.getPayload());
        payload.put("payload", sanitized == null ? new LinkedHashMap<>() : sanitized);
        return payload;
    }

    private int defaultNumber(Integer value) {
        return value == null ? 0 : value;
    }

    private String defaultFinishReason(String finishReason) {
        return (finishReason == null || finishReason.isBlank()) ? "stop" : finishReason;
    }

    private String defaultProgressStatus(String status) {
        return (status == null || status.isBlank()) ? "in-progress" : status;
    }

    private String protocolLine(String prefix, Object value) throws JsonProcessingException {
        return prefix + ":" + objectMapper.writeValueAsString(value) + "\n";
    }
}
