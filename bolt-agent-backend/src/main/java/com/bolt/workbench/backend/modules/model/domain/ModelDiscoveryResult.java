package com.bolt.workbench.backend.modules.model.domain;

import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
import com.bolt.workbench.backend.modules.model.application.discovery.ModelCatalogLoadSource;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 单 Provider 动态模型目录发现结果。该对象只携带安全状态，不包含明文 credential。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ModelDiscoveryResult {

    private String provider;
    private boolean attempted;
    private boolean succeeded;
    private boolean usedCredential;
    private ModelDiscoveryMode mode;
    private String failureCode;
    private String failureMessage;
    private ModelCatalogLoadSource source;
    @Builder.Default
    private List<ModelInfo> dynamicModels = List.of();

    public static ModelDiscoveryResult notAttempted(String provider, ModelDiscoveryMode mode, String failureCode) {
        return ModelDiscoveryResult.builder()
                .provider(provider)
                .attempted(false)
                .succeeded(false)
                .usedCredential(false)
                .mode(mode)
                .failureCode(failureCode)
                .dynamicModels(List.of())
                .build();
    }

    public static ModelDiscoveryResult succeeded(String provider, ModelDiscoveryMode mode, boolean usedCredential, List<ModelInfo> dynamicModels) {
        return succeeded(provider, mode, usedCredential, ModelCatalogLoadSource.RUNTIME_DISCOVERY, dynamicModels);
    }

    /**
     * 成功结果携带目录来源，供 `/api/models` discovery/status additive 字段追踪降级路径。
     */
    public static ModelDiscoveryResult succeeded(
            String provider,
            ModelDiscoveryMode mode,
            boolean usedCredential,
            ModelCatalogLoadSource source,
            List<ModelInfo> dynamicModels) {
        return ModelDiscoveryResult.builder()
                .provider(provider)
                .attempted(true)
                .succeeded(true)
                .usedCredential(usedCredential)
                .mode(mode)
                .source(source)
                .dynamicModels(dynamicModels == null ? List.of() : List.copyOf(dynamicModels))
                .build();
    }

    public static ModelDiscoveryResult failed(String provider, ModelDiscoveryMode mode, boolean usedCredential, String failureCode, String failureMessage) {
        return ModelDiscoveryResult.builder()
                .provider(provider)
                .attempted(true)
                .succeeded(false)
                .usedCredential(usedCredential)
                .mode(mode)
                .failureCode(failureCode)
                .failureMessage(failureMessage)
                .dynamicModels(List.of())
                .build();
    }

    /**
     * static catalog 兜底结果不携带动态模型列表，由目录应用服务继续合并 provider 静态模型。
     */
    public static ModelDiscoveryResult staticCatalog(String provider, ModelDiscoveryMode mode, boolean usedCredential, String failureCode) {
        return ModelDiscoveryResult.builder()
                .provider(provider)
                .attempted(true)
                .succeeded(true)
                .usedCredential(usedCredential)
                .mode(mode)
                .failureCode(failureCode)
                .source(ModelCatalogLoadSource.STATIC_CATALOG)
                .dynamicModels(List.of())
                .build();
    }
}
