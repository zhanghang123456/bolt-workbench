package com.bolt.workbench.backend.modules.chat.api.mapper.observation;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.api.dto.observation.ChatObservationRequestDto;
import com.bolt.workbench.backend.modules.chat.api.dto.observation.ChatObservationResponseDto;
import com.bolt.workbench.backend.modules.chat.api.dto.observation.ChatObservationResultDto;
import com.bolt.workbench.backend.modules.chat.application.react.observation.AgentObservationSubmitCommand;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationResult;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

/**
 * observation API mapper 统一负责 DTO 与应用层命令的转换，避免 controller 手写字段拷贝。
 */
@Component
public class ChatObservationApiMapper {

    /**
     * 请求映射时校验 runId、stepIndex 与 batchId，保证非法输入尽早进入统一 4xx 处理。
     */
    public AgentObservationSubmitCommand toSubmitCommand(String runId, ChatObservationRequestDto request) {
        ChatObservationRequestDto safeRequest = requireNonNull(request, "observation request is required");
        Integer stepIndex = requireNonNull(safeRequest.getStepIndex(), "stepIndex is required");
        if (stepIndex <= 0) {
            throw new InvalidRequestException("stepIndex must be greater than 0");
        }
        return AgentObservationSubmitCommand.builder()
                .runId(requireText(runId, "runId is required").trim())
                .observationBatch(AgentObservationBatch.builder()
                        .stepIndex(stepIndex)
                        .batchId(requireText(safeRequest.getBatchId(), "batchId is required").trim())
                        .results(toResults(safeRequest.getResults()))
                        .workspaceSummary(safeRequest.getWorkspaceSummary())
                        .previewState(safeRequest.getPreviewState())
                        .clientTimestamp(safeRequest.getClientTimestamp())
                        .build())
                .build();
    }

    /**
     * 响应映射时直接输出 step 四态字符串，不额外暴露内部运行会话对象。
     */
    public ChatObservationResponseDto toResponse(AgentObservationAcceptResult result) {
        AgentObservationAcceptResult safeResult = requireNonNull(result, "result is required");
        return new ChatObservationResponseDto(
                safeResult.getRunId(),
                safeResult.getStepIndex(),
                safeResult.getBatchId(),
                safeResult.isDuplicate(),
                safeResult.getStepStatus() == null ? null : safeResult.getStepStatus().name(),
                safeResult.getStopReason() == null ? null : safeResult.getStopReason().getCode());
    }

    /**
     * 结果列表为空时回传空集合，避免后续 observation 汇总器自己再做空判断分叉。
     */
    private List<AgentObservationResult> toResults(List<ChatObservationResultDto> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return results.stream()
                .map(result -> AgentObservationResult.builder()
                        .actionId(result.getActionId())
                        .status(result.getStatus())
                        .summary(result.getSummary())
                        .toolName(result.getToolName())
                        .exitCode(result.getExitCode())
                        .stdoutPreview(result.getStdoutPreview())
                        .stderrPreview(result.getStderrPreview())
                        .writtenFiles(result.getWrittenFiles())
                        .truncated(result.getTruncated())
                        .errorCode(result.getErrorCode())
                        .errorMessage(result.getErrorMessage())
                        .build())
                .collect(Collectors.toList());
    }
}
