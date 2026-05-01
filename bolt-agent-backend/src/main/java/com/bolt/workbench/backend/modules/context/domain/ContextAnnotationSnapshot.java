package com.bolt.workbench.backend.modules.context.domain;

import lombok.Value;

/**
 * 聚合最后一条 assistant message 中恢复出的旧 context annotations。
 */
@Value
public class ContextAnnotationSnapshot {

    ChatContextSummary chatSummary;
    CodeContextBuffer codeContextBuffer;

    public static ContextAnnotationSnapshot empty() {
        return new ContextAnnotationSnapshot(null, null);
    }

    public boolean hasChatSummary() {
        return chatSummary != null;
    }

    public boolean hasCodeContextBuffer() {
        return codeContextBuffer != null;
    }
}
