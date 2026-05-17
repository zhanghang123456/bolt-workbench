package com.bolt.workbench.backend.modules.model.domain.invocation;

import lombok.Value;

/**
 * Provider invocation 领域 ID，避免上层直接传递持久化主键裸值。
 */
@Value(staticConstructor = "of")
public class ProviderInvocationId {
    Long value;
}
