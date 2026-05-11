package com.bolt.workbench.backend.modules.model.application.credential;

/**
 * 统一编排 Provider credential 解析入口，屏蔽 profile 与 legacy resolver 的具体组合方式。
 */
public interface ProviderCredentialResolutionService {

    /**
     * 基于请求上下文与 provider 运行时事实解析安全结果，缺失必需 credential 时抛统一业务错误。
     */
    ProviderCredentialResolutionResult resolve(ProviderCredentialResolutionCommand command);
}
