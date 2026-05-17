package com.bolt.workbench.backend.modules.model.api.dto.response;

import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.application.discovery.ModelCatalogLoadSource;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * /api/models additive Provider 目录发现状态。只输出安全状态字段，不输出 credential。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ProviderDiscoveryStatusDto {

    private String provider;
    private boolean implemented;
    private boolean dynamicDiscoveryAttempted;
    private boolean dynamicDiscoverySucceeded;
    private ModelDiscoveryMode modelDiscoveryMode;
    private String failureCode;
    private ModelCatalogLoadSource source;
}
