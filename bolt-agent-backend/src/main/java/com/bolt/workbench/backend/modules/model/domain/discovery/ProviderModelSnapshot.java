package com.bolt.workbench.backend.modules.model.domain.discovery;

import com.bolt.workbench.backend.modules.model.domain.ModelInfo;
import com.bolt.workbench.backend.modules.model.domain.credential.CredentialSource;
import java.time.OffsetDateTime;
import java.util.List;
import lombok.Builder;
import lombok.Value;

/**
 * 动态模型发现快照领域对象，只保存安全摘要与模型列表，不包含明文 credential/baseUrl。
 */
@Value
@Builder(toBuilder = true)
public class ProviderModelSnapshot {
    Long id;
    String provider;
    String cacheKey;
    ProviderModelSnapshotStatus status;
    List<ModelInfo> models;
    CredentialSource credentialSource;
    String failureCode;
    String failureMessage;
    OffsetDateTime expiresAt;
    OffsetDateTime createdAt;
    OffsetDateTime updatedAt;
}
