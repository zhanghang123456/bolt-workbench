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
 * 聚合一次 Chat 执行过程中的最小运行态，避免后续子流程直接散落裸字段。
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
    private String runtimeProfileId;
    private CredentialSource runtimeCredentialSource;
    private boolean responseStarted;
    private boolean errorEmitted;
    /**
     * T07 Block 7：当主链路在 prepareStreamingExecution 中检测到 LlmExecutionOptions.nativeToolMode 启用时置位，
     * 让后续段入口与续写判定可直接读取，避免重复查 options。
     */
    private boolean nativeToolModeEnabled;
    /** native tool calls 累计数量，用于终态 no-call 判定，不依赖 assistant 文本内容。 */
    private int nativeToolCallCount;
    private int nativeAcceptedActionCount;
    private int nativeRejectedActionCount;
    private int nativeCommandActionCount;
    private int nativeRepairAttemptCount;
    private String nativeToolSchemaHash;
    private String nativeToolSchemaVersion;
    private String nativeFailureCode;
    private boolean nativeManifestDeclared;
    @Builder.Default
    private List<String> nativeFilePaths = new ArrayList<>();
    @Builder.Default
    private List<String> nativeContentHashes = new ArrayList<>();
    @Builder.Default
    private List<String> nativeValidationCodes = new ArrayList<>();
    @Builder.Default
    private List<String> nativeRequiredFilePaths = new ArrayList<>();
    @Builder.Default
    private List<String> nativeWrittenFilePaths = new ArrayList<>();

    /**
     * 响应阶段开始写流后置位，后续异常将转成流内 error 而不是继续外抛。
     */
    public void markResponseStarted(ChatStreamPhase responsePhase) {
        this.phase = responsePhase;
        this.responseStarted = true;
    }

    /**
     * 记录 token 片段数，便于后续阶段在同一状态对象上继续扩展续写判断。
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
     * completion 到达时收口 finishReason 与累计 usage，避免最终事件再到处散拿字段。
     */
    public void recordCompletion(ChatFinishReason chatFinishReason, LlmUsage accumulatedUsage) {
        if (chatFinishReason != null) {
            this.finishReason = chatFinishReason;
        }
        this.usage = accumulatedUsage;
    }

    /**
     * 累计完整 assistant 输出，供完成态一次性保存，避免逐 token 入库。
     */
    public void appendAssistantContent(String token) {
        if (token == null || token.isEmpty()) {
            return;
        }
        this.assistantContent = (this.assistantContent == null ? "" : this.assistantContent) + token;
    }

    /**
     * 记录本次 run 已收到的 native tool call 数量，供 Chat 主链路判断 provider no-call。
     */
    public void recordNativeToolCalls(int count) {
        if (count <= 0) {
            return;
        }
        this.nativeToolCallCount += count;
    }

    /**
     * 记录 native tool schema 摘要，供 message/provider metadata 定位本次下发契约。
     */
    public void recordNativeToolSchema(String schemaHash, String schemaVersion) {
        this.nativeToolSchemaHash = schemaHash;
        this.nativeToolSchemaVersion = schemaVersion;
    }

    /**
     * 累计 native ProjectAction 发射结果，只保存路径、hash 与 validation code 等安全摘要。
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
     * 记录模型声明的 required files，后续完成门禁只允许这些文件全部写完后 completed。
     */
    public void recordNativeManifest(List<String> requiredFiles) {
        this.nativeManifestDeclared = true;
        this.nativeRequiredFilePaths.clear();
        if (requiredFiles == null) {
            return;
        }
        for (String requiredFile : requiredFiles) {
            if (requiredFile != null && !requiredFile.isBlank() && !this.nativeRequiredFilePaths.contains(requiredFile)) {
                this.nativeRequiredFilePaths.add(requiredFile);
            }
        }
    }

    /**
     * 记录已完成写入的文件路径，供 manifest 门禁与 repair prompt 计算缺失文件。
     */
    public void recordNativeWrittenFile(String filePath) {
        if (filePath != null && !filePath.isBlank() && !this.nativeWrittenFilePaths.contains(filePath)) {
            this.nativeWrittenFilePaths.add(filePath);
            this.nativeAcceptedActionCount += 1;
        }
    }

    /**
     * 命令动作只算补充动作计数，不能单独构成 build/native 成功。
     */
    public void recordNativeCommandAction(String command) {
        if (command != null && !command.isBlank()) {
            this.nativeCommandActionCount += 1;
            this.nativeAcceptedActionCount += 1;
        }
    }

    /**
     * repair 次数进入运行态，避免主链路把 tool-only 偏航无限续写下去。
     */
    public void recordNativeRepairAttempt() {
        this.nativeRepairAttemptCount += 1;
    }

    /**
     * 记录 native 主链路失败码，便于 no-call / validation / schema 错误在终态 metadata 中可查。
     */
    public void recordNativeFailureCode(String failureCode) {
        if (failureCode != null && !failureCode.isBlank()) {
            this.nativeFailureCode = failureCode;
        }
    }

    /**
     * 记录 runtime profile 的安全摘要，供 stream metadata 与持久化链路复用。
     */
    public void recordRuntimeResolution(
            String provider,
            String model,
            String profileId,
            CredentialSource credentialSource) {
        this.runtimeProvider = provider;
        this.runtimeModel = model;
        this.runtimeProfileId = profileId;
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
