package com.bolt.workbench.backend.modules.model.domain.provider;

import com.fasterxml.jackson.annotation.JsonValue;
import lombok.Builder;
import lombok.Value;

/**
 * ProviderProfile 的稳定标识，便于后续解析链在不暴露实现细节时引用 profile。
 */
@Value
@Builder(toBuilder = true)
public class ProviderProfileId {

    @JsonValue
    String value;

    /**
     * 通过统一工厂创建标识，避免后续调用方散落硬编码字符串包装逻辑。
     */
    public static ProviderProfileId of(String value) {
        return ProviderProfileId.builder()
                .value(value)
                .build();
    }
}
