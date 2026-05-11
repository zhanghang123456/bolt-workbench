package com.bolt.workbench.backend.modules.model.domain.provider;

import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.util.ArrayList;
import java.util.List;

/**
 * 聚合 Provider 解析轨迹，用于记录命中过程而不暴露明文 credential。
 */
@Value
@Builder(toBuilder = true)
public class ProviderResolutionTrace {

    @Singular("step")
    List<ProviderResolutionStep> steps;
    String selectedReason;
    CredentialSource credentialSource;
    String credentialRefId;
    String secretHint;
    ProviderConfigScope resolvedScope;
    boolean legacyUsed;
    String legacyPriorityMode;

    /**
     * 追加安全步骤快照，方便后续 resolver 逐步构建 trace。
     */
    public ProviderResolutionTrace appendStep(ProviderResolutionStep step) {
        List<ProviderResolutionStep> mergedSteps = new ArrayList<>(steps == null ? List.of() : steps);
        mergedSteps.add(step);
        return this.toBuilder()
                .clearSteps()
                .steps(mergedSteps)
                .build();
    }

    /**
     * 在保留已有步骤的前提下写入最终命中结果，避免调用方重复组装整个对象。
     */
    public ProviderResolutionTrace withSelection(
            String selectedReason,
            CredentialSource credentialSource,
            String credentialRefId,
            String secretHint,
            ProviderConfigScope resolvedScope,
            boolean legacyUsed) {
        return this.toBuilder()
                .selectedReason(selectedReason)
                .credentialSource(credentialSource)
                .credentialRefId(credentialRefId)
                .secretHint(secretHint)
                .resolvedScope(resolvedScope)
                .legacyUsed(legacyUsed)
                .build();
    }
}
