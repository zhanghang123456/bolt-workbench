package com.bolt.workbench.backend.modules.model.application.fallback;

/**
 * 任务级 fallback 事件记录入口，实现必须 fail-safe，不能影响主流程降级结果。
 */
public interface ProviderTaskFallbackRecorder {

    /**
     * 记录一次任务级 fallback 终态，不保存 prompt、上下文正文或凭证明文。
     */
    void record(ProviderTaskFallbackRecordCommand command);

    /**
     * 测试和兼容构造器使用的空实现，避免旧单元测试被新依赖牵连。
     */
    static ProviderTaskFallbackRecorder noop() {
        return command -> {
            // 空实现用于保持旧构造器兼容。
        };
    }
}
