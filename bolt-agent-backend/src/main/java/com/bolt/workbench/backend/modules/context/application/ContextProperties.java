package com.bolt.workbench.backend.modules.context.application;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 统一承载 Context 模块的阶段 1.4 开关与限额，避免默认值散落在后续服务实现中。
 */
@Data
@ConfigurationProperties(prefix = "bolt.context")
public class ContextProperties {

    /**
     * 控制默认是否启用 context optimization。
     */
    private boolean enabledDefault = true;

    /**
     * 控制文件选择为空时是否按严格失败处理。
     */
    private boolean strictFileSelection = false;

    /**
     * 限制单轮最多允许进入上下文缓冲区的文件数量。
     */
    private int maxContextFiles = 5;

    /**
     * 控制默认参与增量分析的最近消息窗口大小。
     */
    private int recentMessageWindow = 3;

    /**
     * 限制单个文件可进入上下文的最大字符数。
     */
    private int maxFileSizeChars = 120000;

    /**
     * 控制 ContextSnapshot 记录模式与敏感内容保存边界，默认遵循 C-SECURITY-SNAPSHOT。
     */
    private Snapshot snapshot = new Snapshot();

    @Data
    public static class Snapshot {

        /**
         * best-effort 下快照失败不得影响主流程，strict 预留给后续任务显式提升失败。
         */
        private RecordMode recordMode = RecordMode.BEST_EFFORT;
        private boolean storeBufferText = false;
        private boolean storeSelectedFileContent = false;
        private boolean maskSecrets = true;
        private int maxBufferChars = 200000;
        private int maxSummaryChars = 20000;
        private int maxSelectedFileReasonChars = 2000;
    }

    public enum RecordMode {
        BEST_EFFORT,
        STRICT
    }
}
