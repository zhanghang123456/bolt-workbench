package com.bolt.workbench.backend.modules.chat.application.react.dispatch;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationResult;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 将 observation 原始结构转换成裁剪后的模型回灌摘要，避免主链路直接手拼字符串。
 */
@Component
@RequiredArgsConstructor
public class AgentObservationFeedbackAssembler {

    private final ObjectMapper objectMapper;

    /**
     * 输出稳定的 observation 摘要文本，只包含下一步推理真正需要的安全字段。
     */
    public String assemble(AgentObservationBatch observationBatch) {
        if (observationBatch == null) {
            return "Observation batch is empty.";
        }
        List<String> lines = new ArrayList<>();
        lines.add("Observation batch " + observationBatch.getBatchId() + " for step " + observationBatch.getStepIndex() + ":");
        if (observationBatch.getResults() != null) {
            for (AgentObservationResult result : observationBatch.getResults()) {
                lines.add(formatResult(result));
            }
        }
        if (observationBatch.getWorkspaceSummary() != null && !observationBatch.getWorkspaceSummary().isEmpty()) {
            lines.add("workspaceSummary=" + toCompactJson(observationBatch.getWorkspaceSummary()));
        }
        if (observationBatch.getPreviewState() != null && !observationBatch.getPreviewState().isEmpty()) {
            lines.add("previewState=" + toCompactJson(observationBatch.getPreviewState()));
        }
        return String.join("\n", lines);
    }

    /**
     * 单条结果只保留状态、摘要、命令退出码和裁剪后的预览内容，不回灌完整正文。
     */
    private String formatResult(AgentObservationResult result) {
        if (result == null) {
            return "- [unknown] empty result";
        }
        List<String> parts = new ArrayList<>();
        parts.add("- [" + safe(result.getStatus()) + "] " + safe(result.getToolName()) + "/" + safe(result.getActionId()) + ": " + safe(result.getSummary()));
        if (result.getExitCode() != null) {
            parts.add("exitCode=" + result.getExitCode());
        }
        if (result.getWrittenFiles() != null && !result.getWrittenFiles().isEmpty()) {
            parts.add("writtenFiles=" + result.getWrittenFiles());
        }
        if (result.getStdoutPreview() != null && !result.getStdoutPreview().isBlank()) {
            parts.add("stdoutPreview=" + result.getStdoutPreview());
        }
        if (result.getStderrPreview() != null && !result.getStderrPreview().isBlank()) {
            parts.add("stderrPreview=" + result.getStderrPreview());
        }
        if (result.getErrorCode() != null || result.getErrorMessage() != null) {
            parts.add("error=" + safe(result.getErrorCode()) + ":" + safe(result.getErrorMessage()));
        }
        if (Boolean.TRUE.equals(result.getTruncated())) {
            parts.add("truncated=true");
        }
        return String.join(" | ", parts);
    }

    /**
     * workspace/preview 摘要统一压成一行 JSON，便于模型回看但不污染主文本结构。
     */
    private String toCompactJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            return String.valueOf(value);
        }
    }

    /**
     * 统一处理空文本，避免 observation 摘要里出现 `null` 噪声。
     */
    private String safe(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }
}
