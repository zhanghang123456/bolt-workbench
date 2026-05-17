package com.bolt.workbench.backend.modules.model.application.invocation;

import java.util.Map;

/**
 * Provider 调用审计记录入口，实现必须 fail-safe，不能影响主调用结果。
 */
public interface ProviderInvocationRecorder {

    /**
     * 开始一次调用计时，但不写入逐 token 或中间状态。
     */
    ProviderInvocationAttempt begin(ProviderInvocationRecordCommand command);

    /**
     * 记录成功终态，并保存可用 usage 与安全 metadata。
     */
    void recordSuccess(ProviderInvocationAttempt attempt, ProviderInvocationUsage usage, Map<String, Object> metadata);

    /**
     * 记录失败终态，失败分类由统一 classifier 生成。
     */
    void recordFailure(ProviderInvocationAttempt attempt, Throwable error);

    /**
     * 测试和兼容构造器使用的空实现，保证旧调用点无需感知审计依赖。
     */
    static ProviderInvocationRecorder noop() {
        return new ProviderInvocationRecorder() {
            @Override
            public ProviderInvocationAttempt begin(ProviderInvocationRecordCommand command) {
                return ProviderInvocationAttempt.builder()
                        .traceId(command == null ? null : command.getTraceId())
                        .runId(command == null ? null : command.getRunId())
                        .conversationId(command == null ? null : command.getConversationId())
                        .useCase(command == null ? null : command.getUseCase())
                        .provider(command == null ? null : command.getProvider())
                        .model(command == null ? null : command.getModel())
                        .metadata(command == null ? Map.of() : command.getMetadata())
                        .build();
            }

            @Override
            public void recordSuccess(ProviderInvocationAttempt attempt, ProviderInvocationUsage usage, Map<String, Object> metadata) {
                // 空实现用于保持旧单元测试构造器兼容。
            }

            @Override
            public void recordFailure(ProviderInvocationAttempt attempt, Throwable error) {
                // 空实现用于保持旧单元测试构造器兼容。
            }
        };
    }
}
