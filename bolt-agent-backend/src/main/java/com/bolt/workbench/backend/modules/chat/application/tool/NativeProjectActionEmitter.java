package com.bolt.workbench.backend.modules.chat.application.tool;

import com.bolt.workbench.backend.contract.dto.stream.ProjectActionEventDto;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionStreamEventMapper;
import com.bolt.workbench.backend.modules.chat.application.projectaction.ProjectActionValidator;
import com.bolt.workbench.backend.modules.chat.application.tool.descriptor.ProjectActionToolDescriptors;
import com.bolt.workbench.backend.modules.chat.domain.projectaction.ProjectActionValidationResult;
import com.bolt.workbench.backend.modules.llm.infrastructure.langchain4j.NativeToolCallEvent;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Native ProjectAction 编排器：统一生成 artifact 生命周期，并把每个 native tool-call 委托给单 action adapter。
 */
@Component
@RequiredArgsConstructor
public class NativeProjectActionEmitter {

    private final NativeToolCallAdapter toolCallAdapter;
    private final ProjectActionStreamEventMapper eventMapper;
    private final ProjectActionValidator validator;
    private final ObjectMapper objectMapper;

    /**
     * 将一次模型响应中的 native tool calls 编排为完整 ProjectAction event lifecycle。
     */
    public NativeProjectActionEmissionResult emit(
            String traceId,
            String runId,
            List<NativeToolCallEvent> toolCalls) {
        if (toolCalls == null || toolCalls.isEmpty()) {
            return NativeProjectActionEmissionResult.builder().events(List.of()).build();
        }
        String artifactId = artifactId(runId);
        List<ProjectActionEventDto> events = new ArrayList<>();
        int sequence = 1;
        int accepted = 0;
        int rejected = 0;
        int fileCount = 0;
        long totalPayloadBytes = 0L;
        List<String> filePaths = new ArrayList<>();
        List<String> contentHashes = new ArrayList<>();
        List<String> validationCodes = new ArrayList<>();
        events.add(eventMapper.artifactOpen(traceId, runId, artifactId, sequence++, "Native Project Actions"));

        for (int i = 0; i < toolCalls.size(); i++) {
            NativeToolCallEvent toolCall = toolCalls.get(i);
            if (toolCall != null && ProjectActionToolDescriptors.PROJECT_DECLARE_MANIFEST.equals(toolCall.toolName())) {
                // manifest 只参与后端完成门禁，不向 legacy ProjectAction 事件层下发 UI 动作。
                continue;
            }
            String actionId = actionId(toolCall, i + 1);
            QuotaProbe quotaProbe = quotaProbe(toolCall);
            if (quotaProbe.validWriteFile()) {
                fileCount++;
                totalPayloadBytes += quotaProbe.payloadBytes();
                ProjectActionValidationResult quotaResult = validator.validateArtifactQuota(fileCount, totalPayloadBytes);
                if (quotaResult.isRejected()) {
                    events.add(eventMapper.actionError(
                            traceId, runId, artifactId, actionId, sequence++,
                            quotaResult.getCode(), quotaResult.getMessage()));
                    rejected++;
                    validationCodes.add(quotaResult.getCode());
                    continue;
                }
            }
            List<ProjectActionEventDto> actionEvents = toolCallAdapter.convert(
                    traceId,
                    runId,
                    artifactId,
                    actionId,
                    sequence,
                    toolCall == null ? null : toolCall.toolName(),
                    toolCall == null ? null : toolCall.argumentsJson());
            events.addAll(actionEvents);
            sequence += actionEvents.size();
            if (isRejected(actionEvents)) {
                rejected++;
                collectValidationCode(actionEvents, validationCodes);
            } else if (!actionEvents.isEmpty()) {
                accepted++;
                collectAcceptedFileSummary(actionEvents, filePaths, contentHashes);
            }
        }

        events.add(eventMapper.artifactClose(traceId, runId, artifactId, sequence));
        return NativeProjectActionEmissionResult.builder()
                .events(events)
                .acceptedActionCount(accepted)
                .rejectedActionCount(rejected)
                .filePaths(List.copyOf(filePaths))
                .contentHashes(List.copyOf(contentHashes))
                .validationCodes(List.copyOf(validationCodes))
                .build();
    }

    /**
     * 从成功 file 事件中提取 path/hash 摘要，避免重复解析或保存完整 arguments/content。
     */
    private void collectAcceptedFileSummary(
            List<ProjectActionEventDto> actionEvents,
            List<String> filePaths,
            List<String> contentHashes) {
        if (actionEvents == null || actionEvents.isEmpty()) {
            return;
        }
        for (ProjectActionEventDto event : actionEvents) {
            if (event == null || event.getPayload() == null) {
                continue;
            }
            if ("file.open".equals(event.getEvent())) {
                Object filePath = event.getPayload().get("filePath");
                if (filePath != null) {
                    filePaths.add(String.valueOf(filePath));
                }
            } else if ("file.close".equals(event.getEvent())) {
                Object sha256 = event.getPayload().get("sha256");
                if (sha256 != null) {
                    contentHashes.add(String.valueOf(sha256));
                }
            }
        }
    }

    /**
     * action.error payload 的 code 是 validator rejection 的稳定排障入口。
     */
    private void collectValidationCode(List<ProjectActionEventDto> actionEvents, List<String> validationCodes) {
        if (actionEvents == null || actionEvents.isEmpty()) {
            return;
        }
        Object code = actionEvents.get(0).getPayload() == null ? null : actionEvents.get(0).getPayload().get("code");
        if (code != null) {
            validationCodes.add(String.valueOf(code));
        }
    }

    /**
     * action.error 是单 action 唯一拒绝信号；成功 file/shell 事件不得与其混发。
     */
    private boolean isRejected(List<ProjectActionEventDto> actionEvents) {
        return actionEvents != null
                && actionEvents.size() == 1
                && "action.error".equals(actionEvents.get(0).getEvent());
    }

    /**
     * actionId 优先沿用 provider toolCallId；缺失时生成稳定序号 id。
     */
    private String actionId(NativeToolCallEvent toolCall, int index) {
        if (toolCall != null && toolCall.toolCallId() != null && !toolCall.toolCallId().isBlank()) {
            return toolCall.toolCallId();
        }
        return "action-" + index;
    }

    /**
     * artifactId 后端生成并绑定 runId；runId 缺失时仍给出稳定 native 前缀。
     */
    private String artifactId(String runId) {
        if (runId == null || runId.isBlank()) {
            return "native-tools";
        }
        return "native-tools-" + runId;
    }

    /**
     * 预探 write file 的 quota 维度；JSON 无效或非 write_file 时交给 adapter 生成参数错误。
     */
    private QuotaProbe quotaProbe(NativeToolCallEvent toolCall) {
        if (toolCall == null || !ProjectActionToolDescriptors.PROJECT_WRITE_FILE.equals(toolCall.toolName())) {
            return QuotaProbe.notApplicable();
        }
        try {
            JsonNode node = objectMapper.readTree(toolCall.argumentsJson());
            if (node == null || !node.isObject()) {
                return QuotaProbe.notApplicable();
            }
            String schemaVersion = textOrNull(node, "schemaVersion");
            String operation = textOrNull(node, "operation");
            if (!ProjectActionToolDescriptors.SCHEMA_VERSION.equals(schemaVersion) || !"write".equals(operation)) {
                return QuotaProbe.notApplicable();
            }
            String content = textOrNull(node, "content");
            long bytes = content == null ? 0L : content.getBytes(StandardCharsets.UTF_8).length;
            return new QuotaProbe(true, bytes);
        } catch (Exception ex) {
            return QuotaProbe.notApplicable();
        }
    }

    /**
     * 安全读取 JSON 文本字段；非文本返回 null，由 adapter/validator 负责拒绝。
     */
    private String textOrNull(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value != null && value.isTextual() ? value.asText() : null;
    }

    /**
     * 内部 quota 探测结果，只暴露是否参与配额和 UTF-8 payload 字节数。
     */
    private record QuotaProbe(boolean validWriteFile, long payloadBytes) {
        static QuotaProbe notApplicable() {
            return new QuotaProbe(false, 0L);
        }
    }
}
