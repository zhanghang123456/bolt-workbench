package com.bolt.workbench.backend.modules.context.domain.snapshot;

import lombok.Builder;
import lombok.Value;

/**
 * 表达 context buffer 渲染结果及其是否可回放的安全事实。
 */
@Value
@Builder
public class ContextRenderSnapshot {

    String bufferText;
    boolean bufferTextStored;
    Integer bufferCharCount;
    Integer estimatedTokens;
    boolean summaryIncluded;
    boolean artifactContextIncluded;
    Integer includedFileCount;
    boolean truncated;
    String truncationReason;
    String bufferHash;

    /**
     * 只有明确保存了 buffer 正文且正文非空时，快照才具备回放能力。
     */
    public boolean replayable() {
        return bufferTextStored && bufferText != null && !bufferText.isBlank();
    }
}
