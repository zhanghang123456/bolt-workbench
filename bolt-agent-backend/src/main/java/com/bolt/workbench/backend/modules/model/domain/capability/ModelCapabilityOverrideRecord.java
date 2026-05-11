package com.bolt.workbench.backend.modules.model.domain.capability;

import java.time.OffsetDateTime;
import lombok.Builder;
import lombok.Value;

/**
 * 承载管理员 Override 事实，允许后续 resolver 做字段级覆盖。
 */
@Value
@Builder(toBuilder = true)
public class ModelCapabilityOverrideRecord {

    Long id;
    ModelCapabilityProfile profile;
    OffsetDateTime createdAt;
    OffsetDateTime updatedAt;
    OffsetDateTime deletedAt;

    /**
     * 统一从 override profile 提取 provider，保持查询主键单一。
     */
    public String provider() {
        return profile == null ? null : profile.getProvider();
    }

    /**
     * 统一从 override profile 提取 model，便于后续按 provider + model 合并。
     */
    public String model() {
        return profile == null ? null : profile.getModel();
    }
}
