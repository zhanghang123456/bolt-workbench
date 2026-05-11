package com.bolt.workbench.backend.modules.model.application.runtime;

import com.bolt.workbench.backend.modules.model.domain.provider.ProviderConfigScope;
import com.bolt.workbench.backend.modules.model.domain.provider.ProviderProfile;
import lombok.Builder;
import lombok.Value;

/**
 * 为候选选择器补充查询上下文，避免直接把 repository 顺序细节暴露给主服务。
 */
@Value
@Builder(toBuilder = true)
public class ProviderProfileCandidate {

    ProviderProfile profile;
    ProviderConfigScope scope;
    int priority;
    boolean systemFallback;
}
