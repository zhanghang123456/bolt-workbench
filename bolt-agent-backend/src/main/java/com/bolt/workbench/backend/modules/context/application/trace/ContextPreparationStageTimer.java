package com.bolt.workbench.backend.modules.context.application.trace;

import java.util.concurrent.TimeUnit;

/**
 * 轻量阶段计时器，仅负责把纳秒差值转换为毫秒，避免 trace 依赖 Spring 组件。
 */
public class ContextPreparationStageTimer {

    private final long startedAtNanos;

    /**
     * 固定在创建时捕获起点，避免调用方手动传入时间戳。
     */
    private ContextPreparationStageTimer() {
        this.startedAtNanos = System.nanoTime();
    }

    /**
     * 开始记录一个阶段的耗时，调用方在阶段结束时读取 elapsedMs。
     */
    public static ContextPreparationStageTimer start() {
        return new ContextPreparationStageTimer();
    }

    /**
     * 返回从创建到当前时刻的毫秒耗时，最小值为 0。
     */
    public long elapsedMs() {
        return Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAtNanos));
    }
}
