package com.bolt.workbench.backend.modules.context.application;

/**
 * 由 Context 模块向外部交出 progress 事件，保持与 SSE 写入职责解耦。
 */
public interface ContextProgressSink {

    /**
     * 发送一条 Context 阶段 progress 更新，order 由上游模块按需要统一分配。
     */
    void emit(ContextProgressUpdate update);

    record ContextProgressUpdate(String type, String label, String status, Integer order, String message) {

        /**
         * 创建符合旧协议字段名的 progress 事件，但不在 Context 模块内分配全局顺序。
         */
        public static ContextProgressUpdate of(String label, String status, String message) {
            return new ContextProgressUpdate("progress", label, status, null, message);
        }
    }
}
