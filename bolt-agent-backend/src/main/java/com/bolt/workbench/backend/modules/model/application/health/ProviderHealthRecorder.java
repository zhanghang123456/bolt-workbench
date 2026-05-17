package com.bolt.workbench.backend.modules.model.application.health;

import com.bolt.workbench.backend.modules.model.application.runtime.ProviderRuntimeUseCase;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSignal;
import com.bolt.workbench.backend.modules.model.domain.health.ProviderHealthSnapshot;

/**
 * 记录 Provider 被动健康信号；实现必须保证自身失败不影响主调用。
 */
public interface ProviderHealthRecorder {

    /**
     * 记录一次成功信号，供后续降级策略判断最近健康状态。
     */
    void recordSuccess(ProviderHealthSignal signal);

    /**
     * 记录一次失败信号，失败分类由调用方或审计记录器提前归一。
     */
    void recordFailure(ProviderHealthSignal signal);

    /**
     * 查询当前 provider/model/useCase 组合的最近健康快照。
     */
    ProviderHealthSnapshot snapshot(String provider, String model, ProviderRuntimeUseCase useCase);
}
