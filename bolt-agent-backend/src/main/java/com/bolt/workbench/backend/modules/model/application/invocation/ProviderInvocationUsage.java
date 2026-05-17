package com.bolt.workbench.backend.modules.model.application.invocation;

import lombok.Builder;
import lombok.Value;

/**
 * 调用 usage 的最小表达，避免 invocation 模块依赖 llm 领域对象。
 */
@Value
@Builder
public class ProviderInvocationUsage {
    Integer inputTokens;
    Integer outputTokens;
    Integer totalTokens;
}
