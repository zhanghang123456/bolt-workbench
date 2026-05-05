package com.bolt.workbench.backend.modules.context.domain.snapshot;

import java.util.Objects;
import lombok.Builder;
import lombok.Value;

/**
 * 保存 Context 输入侧的多维 hash，用于后续判断快照是否可复用。
 */
@Value
@Builder
public class ContextInputFingerprint {

    String messagesHash;
    String workspaceIndexHash;
    String lockedFilesHash;
    String ignoredPathsHash;
    String modelSelectionHash;
    String runtimeOptionsHash;
    String combinedHash;

    /**
     * 仅比较综合指纹，避免调用方误把局部 hash 相等当成完整输入一致。
     */
    public boolean sameInput(ContextInputFingerprint other) {
        return other != null && Objects.equals(combinedHash, other.combinedHash);
    }
}
