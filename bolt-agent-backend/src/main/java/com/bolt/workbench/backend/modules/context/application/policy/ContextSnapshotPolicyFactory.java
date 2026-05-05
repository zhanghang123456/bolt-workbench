package com.bolt.workbench.backend.modules.context.application.policy;

import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotPolicy;
import org.springframework.stereotype.Component;

/**
 * 将配置项转换为领域 snapshot policy，避免持久化侧直接读取 Spring 配置。
 */
@Component
public class ContextSnapshotPolicyFactory {

    private final ContextProperties contextProperties;

    public ContextSnapshotPolicyFactory(ContextProperties contextProperties) {
        this.contextProperties = contextProperties;
    }

    /**
     * 生成当前环境生效的快照策略，并对长度上限做安全兜底。
     */
    public ContextSnapshotPolicy create() {
        ContextProperties.Snapshot snapshot = contextProperties.getSnapshot();
        if (snapshot == null) {
            return ContextSnapshotPolicy.productionDefault();
        }
        return ContextSnapshotPolicy.builder()
                .storeBufferText(snapshot.isStoreBufferText())
                .storeSelectedFileContent(snapshot.isStoreSelectedFileContent())
                .maskSecrets(snapshot.isMaskSecrets())
                .maxBufferChars(positiveOrDefault(snapshot.getMaxBufferChars(), 200000))
                .maxSummaryChars(positiveOrDefault(snapshot.getMaxSummaryChars(), 20000))
                .maxSelectedFileReasonChars(positiveOrDefault(snapshot.getMaxSelectedFileReasonChars(), 2000))
                .build();
    }

    private int positiveOrDefault(int value, int defaultValue) {
        return value > 0 ? value : defaultValue;
    }
}
