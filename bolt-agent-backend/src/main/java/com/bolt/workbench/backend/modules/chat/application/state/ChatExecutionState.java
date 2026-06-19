package com.bolt.workbench.backend.modules.chat.application.state;

import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import java.util.ArrayList;
import java.util.List;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
 * 聚合一次 Chat 执行过程中的运行状态。
 */
@Getter
@Setter
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class ChatExecutionState {

    private ChatRunId runId;
    private ChatStreamPhase phase;
    private ChatFinishReason finishReason;
    private Integer segmentCount;
    private Integer responseSegmentCount;
    private LlmUsage usage;
    private String assistantContent;
    private String runtimeProvider;
    private String runtimeModel;
    private CredentialSource runtimeCredentialSource;
    private boolean responseStarted;
    private boolean errorEmitted;
    /** 标记本次执行是否启用了 native tool mode。 */
    private boolean nativeToolModeEnabled;
    /** 已接收的 native tool call 数量。 */
    private int nativeToolCallCount;
    private int nativeAcceptedActionCount;
    private int nativeRejectedActionCount;
    private int nativeCommandActionCount;
    private int nativeRepairAttemptCount;
    private String nativeToolSchemaHash;
    private String nativeFailureCode;
    private String reactStopReason;
    @Builder.Default
    private List<String> nativeFilePaths = new ArrayList<>();
    @Builder.Default
    private List<String> nativeContentHashes = new ArrayList<>();
    @Builder.Default
    private List<String> nativeValidationCodes = new ArrayList<>();
    @Builder.Default
    private List<String> nativeWrittenFilePaths = new ArrayList<>();

    /**
     * 标记响应已开始写出，并同步当前阶段。
     */
    public void markResponseStarted(ChatStreamPhase responsePhase) {
        this.phase = responsePhase;
        this.responseStarted = true;
    }

    /**
     * 累计已输出的 token 片段数。
     */
    public void recordSegment() {
        this.segmentCount = (this.segmentCount == null ? 0 : this.segmentCount) + 1;
    }

    /**
     * 每个 llm response 段完成后递增，用于 continuation 上限判断而不污染 token 计数。
     */
    public void recordResponseSegment() {
        this.responseSegmentCount = (this.responseSegmentCount == null ? 0 : this.responseSegmentCount) + 1;
    }

    /**
     * 记录完成态的 finish reason 和累计 usage。
     */
    public void recordCompletion(ChatFinishReason chatFinishReason, LlmUsage accumulatedUsage) {
        if (chatFinishReason != null) {
            this.finishReason = chatFinishReason;
        }
        this.usage = accumulatedUsage;
    }

    /**
     * 累计 assistant 输出文本。
     */
    public void appendAssistantContent(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        this.assistantContent = (this.assistantContent == null ? "" : this.assistantContent) + token;
    }

    /**
     * 累计本次运行收到的 native tool call 数量。
     */
    public void recordNativeToolCalls(int count) {
        if (count <= 0) {
            return;
        }
        this.nativeToolCallCount += count;
    }

    /**
     * 记录本次执行使用的 native tool schema 摘要。
     */
    public void recordNativeToolSchema(String schemaHash) {
        this.nativeToolSchemaHash = schemaHash;
    }

    /**
     * 累计 native ProjectAction 的统计摘要。
     */
    public void recordNativeEmission(int acceptedCount, int rejectedCount, List<String> filePaths, List<String> contentHashes, List<String> validationCodes) {
        this.nativeAcceptedActionCount += Math.max(acceptedCount, 0);
        this.nativeRejectedActionCount += Math.max(rejectedCount, 0);
        if (filePaths != null) {
            this.nativeFilePaths.addAll(filePaths);
        }
        if (contentHashes != null) {
            this.nativeContentHashes.addAll(contentHashes);
        }
        if (validationCodes != null) {
            this.nativeValidationCodes.addAll(validationCodes);
        }
    }

    /**
     * 记录已完成写入的文件路径。
     */
    public void recordNativeWrittenFile(String filePath) {
        if (filePath != null && !filePath.isBlank() && !this.nativeWrittenFilePaths.contains(filePath)) {
            this.nativeWrittenFilePaths.add(filePath);
            this.nativeAcceptedActionCount += 1;
        }
    }

    /**
     * 累计命令类动作数量。
     */
    public void recordNativeCommandAction(String command) {
        if (command != null && !command.isBlank()) {
            this.nativeCommandActionCount += 1;
            this.nativeAcceptedActionCount += 1;
        }
    }

    /**
     * 累计 repair 尝试次数。
     */
    public void recordNativeRepairAttempt() {
        this.nativeRepairAttemptCount += 1;
    }

    /**
     * 记录 native 主链路失败码。
     */
    public void recordNativeFailureCode(String failureCode) {
        if (failureCode != null && !failureCode.isBlank()) {
            this.nativeFailureCode = failureCode;
        }
    }

    /**
     * 记录运行时 provider、model 和 credential 来源摘要。
     */
    public void recordRuntimeResolution(
            String provider,
            String model,
            CredentialSource credentialSource) {
        this.runtimeProvider = provider;
        this.runtimeModel = model;
        this.runtimeCredentialSource = credentialSource;
    }

    /**
     * started 后错误只允许发出一次 error 事件，防止终止信号重复污染协议流。
     */
    public boolean markErrorEmitted() {
        if (this.errorEmitted) {
            return false;
        }
        this.errorEmitted = true;
        return true;
    }
}
