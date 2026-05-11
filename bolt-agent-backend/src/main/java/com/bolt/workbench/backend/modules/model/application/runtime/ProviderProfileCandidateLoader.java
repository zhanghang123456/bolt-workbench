package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.application.profile.ProviderProfileQueryService;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import java.util.ArrayList;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 负责根据请求上下文加载 profile 候选，统一收敛 workspace/system 的查询顺序。
 */
@Component
@RequiredArgsConstructor
public class ProviderProfileCandidateLoader {

    private final ProviderProfileQueryService providerProfileQueryService;

    /**
     * 当前阶段优先使用 workspace scope，缺失时回退到 system；其余作用域留给后续扩展。
     */
    public List<ProviderProfileCandidate> load(
            ProviderRuntimeResolutionCommand command,
            String provider) {
        ProviderConfigScope scope = resolvePrimaryScope(command);
        String scopeTargetId = resolveScopeTargetId(command, scope);
        List<ProviderProfile> profiles = providerProfileQueryService.listCandidates(scope, scopeTargetId, provider);
        List<ProviderProfileCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < profiles.size(); index++) {
            ProviderProfile profile = profiles.get(index);
            candidates.add(ProviderProfileCandidate.builder()
                    .profile(profile)
                    .scope(profile == null ? scope : profile.getScope())
                    .priority(index)
                    .systemFallback(profile != null && profile.isSystemScope() && scope != ProviderConfigScope.SYSTEM)
                    .build());
        }
        return List.copyOf(candidates);
    }

    /**
     * 请求中存在 workspaceId 时优先走 workspace profile，否则直接落到 system。
     */
    private ProviderConfigScope resolvePrimaryScope(ProviderRuntimeResolutionCommand command) {
        if (command != null
                && command.getRequestContext() != null
                && command.getRequestContext().getWorkspaceId() != null
                && !command.getRequestContext().getWorkspaceId().isBlank()) {
            return ProviderConfigScope.WORKSPACE;
        }
        return ProviderConfigScope.SYSTEM;
    }

    /**
     * 仅对需要 targetId 的 scope 读取上下文字段，避免 system 查询被无意义条件污染。
     */
    private String resolveScopeTargetId(ProviderRuntimeResolutionCommand command, ProviderConfigScope scope) {
        if (scope != ProviderConfigScope.WORKSPACE || command == null || command.getRequestContext() == null) {
            return null;
        }
        return command.getRequestContext().getWorkspaceId();
    }
}
