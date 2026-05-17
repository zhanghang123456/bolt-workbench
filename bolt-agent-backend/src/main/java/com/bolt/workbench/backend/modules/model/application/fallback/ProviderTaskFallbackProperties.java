package com.bolt.workbench.backend.modules.model.application.fallback;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 任务级 fallback 配置，按 useCase 指定备用 provider/model。
 */
@Data
@Component
@ConfigurationProperties(prefix = "bolt.provider.task-fallback")
public class ProviderTaskFallbackProperties {

    private Map<String, BackupModel> useCases = new LinkedHashMap<>();

    /**
     * 从配置中读取指定 useCase 的备用模型，缺失时显式返回 empty。
     */
    public Optional<ModelSelection> resolveBackupSelection(ProviderRuntimeUseCase useCase) {
        if (useCase == null || useCases == null || useCases.isEmpty()) {
            return Optional.empty();
        }
        BackupModel backupModel = useCases.get(useCase.name());
        if (backupModel == null) {
            backupModel = useCases.get(useCase.name().toLowerCase(Locale.ROOT));
        }
        if (backupModel == null || isBlank(backupModel.getProvider()) || isBlank(backupModel.getModel())) {
            return Optional.empty();
        }
        return Optional.of(new ModelSelection(backupModel.getProvider(), backupModel.getModel()));
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /**
     * 单个 useCase 的备用模型配置，保持字段名直观映射 YAML。
     */
    @Data
    public static class BackupModel {
        private String provider;
        private String model;
    }
}
