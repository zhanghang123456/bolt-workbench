package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionStep;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import org.springframework.stereotype.Component;

/**
 * 在 credential trace 基础上补充 runtime 选择、capability 校验等安全步骤。
 */
@Component
public class ProviderResolutionTraceBuilder {

    /**
     * 复用 credential 阶段已有步骤，再附加 config-only 运行时选择与 capability 校验，不引入明文信息。
     */
    public ProviderResolutionTrace build(
            ModelCapabilityProfile capabilityProfile,
            ModelCapabilityValidationResult validationResult,
            ProviderCredentialResolutionResult credentialResolutionResult) {
        ProviderResolutionTrace trace = credentialResolutionResult == null || credentialResolutionResult.getResolutionTrace() == null
                ? ProviderResolutionTrace.builder().legacyPriorityMode("config-only").build()
                : credentialResolutionResult.getResolutionTrace();
        trace = trace.appendStep(buildRuntimeSelectionStep(credentialResolutionResult));
        trace = trace.appendStep(buildCapabilityStep(capabilityProfile, validationResult));
        ProviderConfigScope resolvedScope = inferScope(credentialResolutionResult);
        return trace.withSelection(
                "runtime-config-only",
                credentialResolutionResult == null ? null : credentialResolutionResult.getCredentialSource(),
                credentialResolutionResult == null || credentialResolutionResult.getCredentialRef() == null
                        ? null
                        : credentialResolutionResult.getCredentialRef().getReferenceId(),
                null,
                resolvedScope,
                credentialResolutionResult != null
                        && credentialResolutionResult.getResolutionTrace() != null
                        && credentialResolutionResult.getResolutionTrace().isLegacyUsed());
    }

    /**
     * 显式记录 config-only runtime 选择结果，便于后续审计后端配置/default 命中情况。
     */
    private ProviderResolutionStep buildRuntimeSelectionStep(ProviderCredentialResolutionResult credentialResolutionResult) {
        return ProviderResolutionStep.builder()
                .source("runtime-config-only")
                .scope(inferScope(credentialResolutionResult))
                .referenceId(credentialResolutionResult == null || credentialResolutionResult.getCredentialRef() == null
                        ? null
                        : credentialResolutionResult.getCredentialRef().getReferenceId())
                .reason(credentialResolutionResult == null || !credentialResolutionResult.isResolved()
                        ? "credential-missing"
                        : "credential-resolved")
                .matched(credentialResolutionResult != null && credentialResolutionResult.isResolved())
                .selected(credentialResolutionResult != null && credentialResolutionResult.isResolved())
                .legacy(false)
                .credentialRefId(credentialResolutionResult == null || credentialResolutionResult.getCredentialRef() == null
                        ? null
                        : credentialResolutionResult.getCredentialRef().getReferenceId())
                .build();
    }

    /**
     * 记录 capability 校验是通过、告警还是 strict 违例，避免运行时决策只停留在日志中。
     */
    private ProviderResolutionStep buildCapabilityStep(
            ModelCapabilityProfile capabilityProfile,
            ModelCapabilityValidationResult validationResult) {
        String reason = "capability-ok";
        boolean matched = capabilityProfile != null;
        if (validationResult != null && validationResult.hasViolations()) {
            reason = "capability-strict-violation";
        } else if (validationResult != null && validationResult.hasWarnings()) {
            reason = "capability-warning";
        }
        return ProviderResolutionStep.builder()
                .source("model-capability")
                .reason(reason)
                .matched(matched)
                .selected(matched)
                .legacy(false)
                .referenceId(capabilityProfile == null ? null : capabilityProfile.getProvider() + ":" + capabilityProfile.getModel())
                .build();
    }

    /**
     * 未选中 profile 时，尽量从 credential 阶段结果推断最终作用域，保持 runtime profile 语义完整。
     */
    private ProviderConfigScope inferScope(ProviderCredentialResolutionResult credentialResolutionResult) {
        if (credentialResolutionResult == null || credentialResolutionResult.getResolutionTrace() == null) {
            return ProviderConfigScope.ENVIRONMENT;
        }
        ProviderConfigScope scope = credentialResolutionResult.getResolutionTrace().getResolvedScope();
        return scope == null ? ProviderConfigScope.ENVIRONMENT : scope;
    }
}
