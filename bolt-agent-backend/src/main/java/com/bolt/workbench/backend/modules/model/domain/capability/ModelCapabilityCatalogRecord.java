package com.bolt.workbench.backend.modules.model.domain.capability;

import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.Value;

/**
 * 承载模型能力目录事实，供仓储层读写 catalog 记录。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityCatalogRecord {

    Long id;
    ModelCapabilityProfile profile;
    OffsetDateTime createdAt;
    OffsetDateTime updatedAt;
    OffsetDateTime deletedAt;

    /**
     * 统一从 profile 提取 provider，避免上层重复维护两份标识。
     */
    public String provider() {
        return profile == null ? null : profile.getProvider();
    }

    /**
     * 统一从 profile 提取 model，避免目录记录与能力对象发生漂移。
     */
    public String model() {
        return profile == null ? null : profile.getModel();
    }
}
