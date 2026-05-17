package com.bolt.workbench.backend.modules.model.application.fallback;

import com.bolt.workbench.backend.common.dto.RequestContext;
import com.bolt.workbench.backend.modules.model.application.health.ProviderFailureClassifier;
import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.ModelSelection;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackOutcome;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderFailureCategory;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderFallbackPolicy;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderRuntimeProfile;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 统一解析和记录任务级 fallback，避免各调用点重复拼安全审计事实。
 */
@Service
@RequiredArgsConstructor
public class ProviderTaskFallbackService {

    private static final EnumSet<ProviderRuntimeUseCase> SUPPORTED_USE_CASES = EnumSet.of(
            ProviderRuntimeUseCase.PROMPT_ENHANCE,
            ProviderRuntimeUseCase.CONTEXT_SUMMARY,
            ProviderRuntimeUseCase.CONTEXT_FILE_SELECTION,
            ProviderRuntimeUseCase.MODEL_CATALOG_LOAD);

    private final ProviderTaskFallbackProperties properties;
    private final ProviderFailureClassifier providerFailureClassifier;
    private final ProviderTaskFallbackRecorder providerTaskFallbackRecorder;

    /**
     * 根据 runtime profile policy 优先解析备用模型，缺失时回退到 useCase 配置。
     */
    public Optional<ModelSelection> resolveBackupSelection(
            ProviderRuntimeUseCase useCase,
            ProviderRuntimeProfile primaryRuntimeProfile,
            ModelSelection requestedSelection,
            String requestedProvider) {
        if (!SUPPORTED_USE_CASES.contains(useCase)) {
            return Optional.empty();
        }
        if (useCase == ProviderRuntimeUseCase.MODEL_CATALOG_LOAD) {
            return Optional.empty();
        }
        Optional<ModelSelection> policySelection = resolvePolicyBackup(primaryRuntimeProfile);
        Optional<ModelSelection> configuredSelection = policySelection.isPresent()
                ? policySelection
                : properties.resolveBackupSelection(useCase);
        return configuredSelection.filter(selection -> !sameSelection(selection, primaryRuntimeProfile, requestedSelection, requestedProvider));
    }

    /**
     * 复用统一失败分类器，不在 fallback 分支内自行解释异常类型。
     */
    public ProviderFailureCategory classify(Throwable throwable) {
        return providerFailureClassifier.classify(throwable);
    }

    /**
     * 记录最终 fallback outcome，只写入 provider/model/useCase/category 等安全事实。
     */
    public void recordOutcome(
            RequestContext requestContext,
            ProviderRuntimeUseCase useCase,
            ProviderRuntimeProfile primaryRuntimeProfile,
            ModelSelection requestedSelection,
            String requestedProvider,
            ModelSelection backupSelection,
            ProviderTaskFallbackOutcome outcome,
            ProviderFailureCategory failureCategory,
            String reason,
            Map<String, Object> metadata) {
        if (!SUPPORTED_USE_CASES.contains(useCase)) {
            return;
        }
        providerTaskFallbackRecorder.record(ProviderTaskFallbackRecordCommand.builder()
                .traceId(requestContext == null ? null : requestContext.getTraceId())
                .runId(requestContext == null ? null : requestContext.getRequestId())
                .conversationId(requestContext == null ? null : requestContext.getConversationId())
                .useCase(useCase)
                .primaryProvider(resolvePrimaryProvider(primaryRuntimeProfile, requestedSelection, requestedProvider))
                .primaryModel(resolvePrimaryModel(primaryRuntimeProfile, requestedSelection))
                .backupProvider(backupSelection == null ? null : backupSelection.getProvider())
                .backupModel(backupSelection == null ? null : backupSelection.getModel())
                .outcome(outcome)
                .failureCategory(failureCategory)
                .reason(reason)
                .metadata(safeMetadata(metadata))
                .build());
    }

    private Optional<ModelSelection> resolvePolicyBackup(ProviderRuntimeProfile runtimeProfile) {
        if (runtimeProfile == null || !Boolean.TRUE.equals(runtimeProfile.getFallbackAllowed())) {
            return Optional.empty();
        }
        ProviderFallbackPolicy policy = runtimeProfile.getFallbackPolicy();
        if (policy == null
                || !Boolean.TRUE.equals(policy.getEnabled())
                || isBlank(policy.getFallbackProvider())
                || isBlank(policy.getFallbackModel())) {
            return Optional.empty();
        }
        return Optional.of(new ModelSelection(policy.getFallbackProvider(), policy.getFallbackModel()));
    }

    private boolean sameSelection(
            ModelSelection backupSelection,
            ProviderRuntimeProfile runtimeProfile,
            ModelSelection requestedSelection,
            String requestedProvider) {
        String primaryProvider = resolvePrimaryProvider(runtimeProfile, requestedSelection, requestedProvider);
        String primaryModel = resolvePrimaryModel(runtimeProfile, requestedSelection);
        return equalsIgnoreCase(backupSelection.getProvider(), primaryProvider)
                && equalsIgnoreCase(backupSelection.getModel(), primaryModel);
    }

    private String resolvePrimaryProvider(ProviderRuntimeProfile runtimeProfile, ModelSelection requestedSelection, String requestedProvider) {
        if (runtimeProfile != null && !isBlank(runtimeProfile.getProvider())) {
            return runtimeProfile.getProvider();
        }
        if (!isBlank(requestedProvider)) {
            return requestedProvider;
        }
        return requestedSelection == null ? null : requestedSelection.getProvider();
    }

    private String resolvePrimaryModel(ProviderRuntimeProfile runtimeProfile, ModelSelection requestedSelection) {
        if (runtimeProfile != null && !isBlank(runtimeProfile.getModel())) {
            return runtimeProfile.getModel();
        }
        return requestedSelection == null ? null : requestedSelection.getModel();
    }

    private Map<String, Object> safeMetadata(Map<String, Object> metadata) {
        if (metadata == null || metadata.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> safe = new LinkedHashMap<>();
        metadata.forEach((key, value) -> {
            if (key != null && !isSensitiveKey(key)) {
                safe.put(key, value instanceof String text ? truncate(text) : value);
            }
        });
        return Map.copyOf(safe);
    }

    private boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains("apikey")
                || normalized.contains("api_key")
                || normalized.contains("authorization")
                || normalized.contains("token")
                || normalized.contains("secret")
                || normalized.contains("cookie")
                || normalized.equals("key");
    }

    private String truncate(String value) {
        return value == null || value.length() <= 256 ? value : value.substring(0, 256);
    }

    private boolean equalsIgnoreCase(String left, String right) {
        return left == null ? right == null : right != null && left.equalsIgnoreCase(right);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
