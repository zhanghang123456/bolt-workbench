package com.bolt.workbench.backend.modules.model.infrastructure.fallback;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackEvent;
import com.bolt.workbench.backend.modules.model.domain.fallback.ProviderTaskFallbackEventRepository;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.stereotype.Repository;

/**
 * 进程内 fallback 事件仓储，为本阶段提供可查询的最小审计记录。
 */
@Repository
public class InMemoryProviderTaskFallbackEventRepository implements ProviderTaskFallbackEventRepository {

    private final CopyOnWriteArrayList<ProviderTaskFallbackEvent> events = new CopyOnWriteArrayList<>();

    /**
     * 保存不可变事件对象，空事件直接忽略以保持记录器 fail-safe。
     */
    @Override
    public ProviderTaskFallbackEvent save(ProviderTaskFallbackEvent event) {
        if (event != null) {
            events.add(event);
        }
        return event;
    }

    /**
     * 按 traceId 返回快照列表，避免调用方拿到内部可变集合。
     */
    @Override
    public List<ProviderTaskFallbackEvent> findByTraceId(String traceId) {
        return events.stream()
                .filter(event -> traceId != null && traceId.equals(event.getTraceId()))
                .toList();
    }

    /**
     * 按 useCase 返回快照列表，供测试和后续 metrics 聚合读取。
     */
    @Override
    public List<ProviderTaskFallbackEvent> findByUseCase(ProviderRuntimeUseCase useCase) {
        return events.stream()
                .filter(event -> useCase != null && useCase == event.getUseCase())
                .toList();
    }
}
