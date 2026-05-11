package com.bolt.workbench.backend.modules.model.application.runtime;

/**
 * 统一解析 provider/profile/credential/capability，输出可直接消费的运行时 profile。
 */
public interface ProviderRuntimeResolutionService {

    ProviderRuntimeResolutionResult resolve(ProviderRuntimeResolutionCommand command);
}
