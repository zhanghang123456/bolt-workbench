package com.bolt.workbench.backend.modules.model.domain.provider;

import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import lombok.Builder;
import lombok.Value;

/**
 * 表达解析链中的单步事实，只保留可安全暴露的来源与原因信息。
 */
@Value
@Builder(toBuilder = true)
public class ProviderResolutionStep {

    Integer order;
    ProviderConfigScope scope;
    String source;
    String referenceId;
    String reason;
    boolean matched;
    boolean selected;
    boolean legacy;
    CredentialSource credentialSource;
    String credentialRefId;
    String secretHint;
}
