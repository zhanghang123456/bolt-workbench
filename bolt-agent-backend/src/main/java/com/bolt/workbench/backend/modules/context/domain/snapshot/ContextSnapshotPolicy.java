package com.bolt.workbench.backend.modules.context.domain.snapshot;

import lombok.Builder;
import lombok.Value;

/**
 * 定义 ContextSnapshot 的存储与脱敏策略，避免领域模型默认扩大敏感数据保存范围。
 */
@Value
@Builder
public class ContextSnapshotPolicy {

    boolean storeBufferText;
    boolean storeSelectedFileContent;
    boolean maskSecrets;
    Integer maxBufferChars;
    Integer maxSummaryChars;
    Integer maxSelectedFileReasonChars;

    /**
     * 生产默认遵循 C-SECURITY-SNAPSHOT：不保存 buffer 和文件正文，并开启脱敏。
     */
    public static ContextSnapshotPolicy productionDefault() {
        return ContextSnapshotPolicy.builder()
                .storeBufferText(false)
                .storeSelectedFileContent(false)
                .maskSecrets(true)
                .maxBufferChars(200000)
                .maxSummaryChars(20000)
                .maxSelectedFileReasonChars(2000)
                .build();
    }
}
