package com.bolt.workbench.backend.modules.model.domain.credential;

import lombok.Builder;
import lombok.Singular;
import lombok.Value;

import java.util.Map;

/**
 * 对外可安全传播的 credential 引用，只保留引用与脱敏摘要。
 */
@Value
@Builder(toBuilder = true)
public class ProviderCredentialRef {

    String referenceId;
    CredentialSource credentialSource;
    String secretHint;
    boolean managed;
    boolean legacy;
    @Singular("attribute")
    Map<String, Object> attributes;
}
