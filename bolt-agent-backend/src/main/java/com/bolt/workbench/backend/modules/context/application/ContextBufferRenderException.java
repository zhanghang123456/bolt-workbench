package com.bolt.workbench.backend.modules.context.application;

/**
 * 标识 context buffer 渲染失败，供 prepare 生命周期把渲染失败与文件选择失败分开记录。
 */
public class ContextBufferRenderException extends RuntimeException {

    /**
     * 保留原始异常 cause，但对外只暴露安全的阶段级错误信息。
     */
    public ContextBufferRenderException(String message, Throwable cause) {
        super(message, cause);
    }
}
