package com.bolt.workbench.backend.modules.chat.application.state;

import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.chat.domain.streamphase.ChatStreamPhase;
import com.bolt.workbench.backend.modules.llm.domain.LlmUsage;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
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
    private Boolean runtimeLegacyUsed;
    private boolean responseStarted;
    private boolean errorEmitted;
    /**
     * T07 Block 7：当主链路在 prepareStreamingExecution 中检测到 LlmExecutionOptions.nativeToolMode 启用时置位，
     * 让后续段入口与续写判定可直接读取，避免重复查 options。
     */
    private boolean nativeToolModeEnabled;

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
     * 记录 runtime profile 的安全摘要，供 stream metadata 与持久化链路复用。
     */
    public void recordRuntimeResolution(
            String provider,
            String model,
            String profileId,
            CredentialSource credentialSource,
            Boolean legacyUsed) {
        this.runtimeProvider = provider;
        this.runtimeModel = model;
        this.runtimeProfileId = profileId;
        this.runtimeCredentialSource = credentialSource;
        this.runtimeLegacyUsed = legacyUsed;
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
