package com.bolt.workbench.backend.modules.model.domain.capability;

import lombok.Builder;
import lombok.Value;

/**
 * 独立表达编码场景建议，避免把推荐理由混入通用能力字段。
 */
@Value
@Builder(toBuilder = true)
public class CodingCapability {

    boolean recommended;
    CapabilityConfidence confidence;
    String rationale;

    /**
     * 创建默认的未知编码能力，供缺省 profile 直接复用。
     */
    public static CodingCapability unknown() {
        return CodingCapability.builder()
                .recommended(false)
                .confidence(CapabilityConfidence.UNKNOWN)
                .rationale("未声明编码建议")
                .build();
    }
}
