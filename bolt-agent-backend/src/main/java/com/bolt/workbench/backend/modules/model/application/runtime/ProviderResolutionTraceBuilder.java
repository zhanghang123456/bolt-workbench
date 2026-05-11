package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.application.capability.ModelCapabilityValidationResult;
import com.bolt.workbench.backend.modules.model.application.credential.ProviderCredentialResolutionResult;
import com.bolt.workbench.backend.modules.model.domain.capability.ModelCapabilityProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionStep;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderResolutionTrace;
import org.springframework.stereotype.Component;

/**
 * 在 credential trace 基础上补充 runtime 选择、capability 校验等安全步骤。
 */
@Component
public class ProviderResolutionTraceBuilder {

    /**
     * 复用 credential 阶段已有步骤，再附加 profile 选择与 capability 校验，不引入明文信息。
     */
    public ProviderResolutionTrace build(
            ProviderProfile selectedProfile,
            ModelCapabilityProfile capabilityProfile,
            ModelCapabilityValidationResult validationResult,
            ProviderCredentialResolutionResult credentialResolutionResult) {
        ProviderResolutionTrace trace = credentialResolutionResult == null || credentialResolutionResult.getResolutionTrace() == null
                ? ProviderResolutionTrace.builder().legacyPriorityMode("after-profile").build()
                : credentialResolutionResult.getResolutionTrace();
        trace = trace.appendStep(buildProfileSelectionStep(selectedProfile));
        trace = trace.appendStep(buildCapabilityStep(capabilityProfile, validationResult));
        ProviderConfigScope resolvedScope = selectedProfile == null ? inferScope(credentialResolutionResult) : selectedProfile.getScope();
        return trace.withSelection(
                selectedProfile == null ? "runtime-credential-only" : "runtime-profile-selected",
                credentialResolutionResult == null ? null : credentialResolutionResult.getCredentialSource(),
                credentialResolutionResult == null || credentialResolutionResult.getCredentialRef() == null
                        ? null
                        : credentialResolutionResult.getCredentialRef().getReferenceId(),
                credentialResolutionResult == null || credentialResolutionResult.getCredentialRef() == null
                        ? null
                        : credentialResolutionResult.getCredentialRef().getSecretHint(),
                resolvedScope,
                credentialResolutionResult != null
                        && credentialResolutionResult.getResolutionTrace() != null
                        && credentialResolutionResult.getResolutionTrace().isLegacyUsed());
    }

    /**
     * 显式记录最终 profile 选择结果，便于后续审计 workspace/system fallback 命中情况。
     */
    private ProviderResolutionStep buildProfileSelectionStep(ProviderProfile selectedProfile) {
        return ProviderResolutionStep.builder()
                .source("runtime-profile-selection")
                .scope(selectedProfile == null ? null : selectedProfile.getScope())
                .referenceId(selectedProfile == null || selectedProfile.getProfileId() == null
                        ? null
                        : selectedProfile.getProfileId().getValue())
                .reason(selectedProfile == null ? "no-profile-selected" : "selected-profile")
                .matched(selectedProfile != null)
                .selected(selectedProfile != null)
                .legacy(false)
                .credentialRefId(selectedProfile == null || selectedProfile.getCredentialRef() == null
                        ? null
                        : selectedProfile.getCredentialRef().getReferenceId())
                .secretHint(selectedProfile == null || selectedProfile.getCredentialRef() == null
                        ? null
                        : selectedProfile.getCredentialRef().getSecretHint())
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
