package com.bolt.workbench.backend.modules.model.domain;

import com.bolt.workbench.backend.modules.model.domain.provider.ModelDiscoveryMode;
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
        return ModelDiscoveryResult.builder()
                .provider(provider)
                .attempted(true)
                .succeeded(true)
                .usedCredential(usedCredential)
                .mode(mode)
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
}
