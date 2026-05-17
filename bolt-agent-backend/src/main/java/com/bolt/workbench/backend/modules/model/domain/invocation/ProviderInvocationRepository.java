package com.bolt.workbench.backend.modules.model.domain.invocation;

import java.util.List;
import java.util.Optional;

/**
 * Provider invocation 审计仓储边界，上层不得感知 MyBatis PO 或查询 DSL。
 */
public interface ProviderInvocationRepository {

    /**
     * 保存一条已脱敏的调用审计记录，并返回带持久化 ID 的领域对象。
     */
    ProviderInvocation save(ProviderInvocation invocation);

    /**
     * 按审计 ID 查询领域对象，供回归测试和后续诊断能力复用。
     */
    Optional<ProviderInvocation> findById(ProviderInvocationId id);

    /**
     * 按 traceId 查询调用事实，避免上层直接访问 mapper。
     */
    List<ProviderInvocation> findByTraceId(String traceId);
}
