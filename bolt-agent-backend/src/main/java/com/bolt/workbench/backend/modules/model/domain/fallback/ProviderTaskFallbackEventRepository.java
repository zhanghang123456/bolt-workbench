package com.bolt.workbench.backend.modules.model.domain.fallback;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import java.util.List;

/**
 * 任务级 fallback 事件仓储，先提供可查询的最小审计事实。
 */
public interface ProviderTaskFallbackEventRepository {

    /**
     * 保存一次 fallback 终态事件，仓储实现不得要求调用方提供敏感原文。
     */
    ProviderTaskFallbackEvent save(ProviderTaskFallbackEvent event);

    /**
     * 按 traceId 查询事件，便于和 provider invocation 审计串联排查。
     */
    List<ProviderTaskFallbackEvent> findByTraceId(String traceId);

    /**
     * 按 useCase 查询事件，供 T07-T09 最小验收和后续指标读取。
     */
    List<ProviderTaskFallbackEvent> findByUseCase(ProviderRuntimeUseCase useCase);
}
