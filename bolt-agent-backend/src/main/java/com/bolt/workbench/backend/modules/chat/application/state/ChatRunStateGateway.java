package com.bolt.workbench.backend.modules.chat.application.state;

/**
 * 抽象 ChatRun 运行态控制入口，统一承载 lock 与 cancellation 的最小能力契约。
 */
public interface ChatRunStateGateway {

    /**
     * 尝试获取 run 级别锁，成功返回 true，失败返回 false。
     */
    boolean tryAcquireLock(String runId);

    /**
     * 尽力释放 run 级别锁，失败不抛错，避免反向污染主链路。
     */
    void releaseLock(String runId);

    /**
     * 写入 run 取消标记，供流式执行过程轮询读取。
     */
    void markCancelled(String runId);

    /**
     * 查询 run 是否已被取消。
     */
    boolean isCancelled(String runId);
}
