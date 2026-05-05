package com.bolt.workbench.backend.modules.context.application.policy;

import static org.assertj.core.api.Assertions.assertThat;

import com.bolt.workbench.backend.modules.context.application.ContextProperties;
import com.bolt.workbench.backend.modules.context.domain.snapshot.ContextSnapshotPolicy;
import org.junit.jupiter.api.Test;

class ContextSnapshotPolicyFactoryTest {

    @Test
    void shouldUseProductionSafeDefaultPolicy() {
        // 默认策略遵循 C-SECURITY-SNAPSHOT，不保存 buffer 和文件正文。
        ContextSnapshotPolicy policy = new ContextSnapshotPolicyFactory(new ContextProperties()).create();

        assertThat(policy.isStoreBufferText()).isFalse();
        assertThat(policy.isStoreSelectedFileContent()).isFalse();
        assertThat(policy.isMaskSecrets()).isTrue();
        assertThat(policy.getMaxBufferChars()).isEqualTo(200000);
        assertThat(policy.getMaxSummaryChars()).isEqualTo(20000);
        assertThat(policy.getMaxSelectedFileReasonChars()).isEqualTo(2000);
    }
}
