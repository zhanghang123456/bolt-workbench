package com.bolt.workbench.backend.modules.context.domain.snapshot;

import com.bolt.workbench.backend.modules.chat.domain.conversation.ChatConversationId;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessageId;
import com.bolt.workbench.backend.modules.chat.domain.runid.ChatRunId;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import lombok.Builder;
import lombok.Getter;

/**
 * ContextSnapshot 聚合根，完整表达一次上下文准备事实但不承担持久化或编排职责。
 */
@Getter
@Builder(toBuilder = true)
public final class ContextSnapshot {

    private final ContextSnapshotId id;
    private final ChatRunId runId;
    private final ChatConversationId conversationId;
    private final ChatMessageId requestMessageId;
    private final ChatMessageId assistantMessageId;
    private final String traceContext;
    private final ModelSelection modelSelection;
    private final String chatMode;
    private final ContextSnapshotStatus status;
    private final String summary;
    private final ContextRenderSnapshot renderSnapshot;
    @Builder.Default
    private final List<ContextSelectedFile> selectedFiles = List.of();
    @Builder.Default
    private final Map<String, Object> usage = Map.of();
    private final ContextInputFingerprint inputFingerprint;
    @Builder.Default
    private final ContextPreparationTrace preparationTrace = ContextPreparationTrace.empty();
    private final ContextSnapshotMetadata metadata;
    private final OffsetDateTime createdAt;
    private final OffsetDateTime updatedAt;

    /**
     * 判断当前快照是否已完成，供后续持久化或查询层筛选终态。
     */
    public boolean completed() {
        return status == ContextSnapshotStatus.COMPLETED;
    }

    /**
     * 委托渲染快照判断 buffer 正文是否已保存且可用于回放。
     */
    public boolean replayable() {
        return renderSnapshot != null && renderSnapshot.replayable();
    }

    /**
     * 汇总 Context 准备链路中的 warning 状态。
     */
    public boolean hasWarnings() {
        return preparationTrace != null && preparationTrace.hasWarnings();
    }

    /**
     * 汇总 Context 准备链路中的 error 状态。
     */
    public boolean hasErrors() {
        return preparationTrace != null && preparationTrace.hasErrors();
    }

    /**
     * 统计被 selector 或系统策略标记为 selected 的文件数量。
     */
    public int selectedFileCount() {
        if (selectedFiles == null) {
            return 0;
        }
        return (int) selectedFiles.stream().filter(ContextSelectedFile::isSelected).count();
    }

    /**
     * 统计最终进入 context buffer 的文件数量。
     */
    public int includedFileCount() {
        if (selectedFiles == null) {
            return 0;
        }
        return (int) selectedFiles.stream().filter(ContextSelectedFile::isIncluded).count();
    }

    /**
     * 判断快照是否实际保存了 buffer 正文。
     */
    public boolean bufferStored() {
        return renderSnapshot != null && renderSnapshot.isBufferTextStored();
    }
}
