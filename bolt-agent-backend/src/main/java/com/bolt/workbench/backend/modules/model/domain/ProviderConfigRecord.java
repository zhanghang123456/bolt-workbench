package com.bolt.workbench.backend.modules.model.domain;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Provider 配置持久化领域对象，仅保留后续任务最小字段。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProviderConfigRecord {

    private Long id;
    private String provider;
    private String baseUrl;
    private Boolean enabled;
    private String source;
    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;
    private Map<String, Object> metadata;
}

