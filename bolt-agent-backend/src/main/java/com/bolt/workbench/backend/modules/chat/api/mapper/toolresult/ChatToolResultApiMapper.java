package com.bolt.workbench.backend.modules.chat.api.mapper.toolresult;

import com.bolt.workbench.backend.common.exception.InvalidRequestException;
import com.bolt.workbench.backend.modules.chat.api.dto.toolresult.ChatToolResultItemDto;
import com.bolt.workbench.backend.modules.chat.api.dto.toolresult.ChatToolResultRequestDto;
import com.bolt.workbench.backend.modules.chat.api.dto.toolresult.ChatToolResultResponseDto;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultAcceptResult;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultBatch;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentToolResultItem;
import com.bolt.workbench.backend.modules.chat.application.react.toolresult.AgentToolResultSubmitCommand;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireNonNull;
import static com.bolt.workbench.backend.common.exception.BizGuards.requireText;

/**
 * tool-results API mapper 统一负责 DTO 与应用层命令的转换，避免 controller 手写字段拷贝。
 */
@Component
public class ChatToolResultApiMapper {

    /**
     * 请求映射时校验 runId、stepIndex 与 submissionId，保证非法输入尽早进入统一 4xx 处理。
     */
    public AgentToolResultSubmitCommand toSubmitCommand(String runId, ChatToolResultRequestDto request) {
        ChatToolResultRequestDto safeRequest = requireNonNull(request, "tool result request is required");
        Integer stepIndex = requireNonNull(safeRequest.getStepIndex(), "stepIndex is required");
        if (stepIndex <= 0) {
            throw new InvalidRequestException("stepIndex must be greater than 0");
        }
        return AgentToolResultSubmitCommand.builder()
                .runId(requireText(runId, "runId is required").trim())
                .toolResultBatch(AgentToolResultBatch.builder()
                        .stepIndex(stepIndex)
                        .submissionId(requireText(safeRequest.getSubmissionId(), "submissionId is required").trim())
                        .toolResults(toResults(safeRequest.getToolResults()))
                        .workspaceSnapshot(safeRequest.getWorkspaceSnapshot())
                        .previewState(safeRequest.getPreviewState())
                        .clientTimestamp(safeRequest.getClientTimestamp())
                        .build())
                .build();
    }

    /**
     * 响应映射时直接输出 step 四态字符串，不额外暴露内部运行会话对象。
     */
    public ChatToolResultResponseDto toResponse(AgentToolResultAcceptResult result) {
        AgentToolResultAcceptResult safeResult = requireNonNull(result, "result is required");
        return new ChatToolResultResponseDto(
                safeResult.getRunId(),
                safeResult.getStepIndex(),
                safeResult.getSubmissionId(),
                safeResult.isDuplicate(),
                safeResult.getStepStatus() == null ? null : safeResult.getStepStatus().name(),
                safeResult.getStopReason() == null ? null : safeResult.getStopReason().getCode());
    }

    /**
     * 结果列表为空时回传空集合，避免后续 tool result 汇总器自己再做空判断分叉。
     */
    private List<AgentToolResultItem> toResults(List<ChatToolResultItemDto> results) {
        if (results == null || results.isEmpty()) {
            return List.of();
        }
        return results.stream()
                .map(result -> AgentToolResultItem.builder()
                        .toolCallId(result.getToolCallId())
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
