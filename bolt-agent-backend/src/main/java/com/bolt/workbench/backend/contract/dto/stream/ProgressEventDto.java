package com.bolt.workbench.backend.contract.dto.stream;

import lombok.Getter;

import java.time.Instant;

@Getter
public class ProgressEventDto extends StreamEventDto {

    private final String stage;
    private final String status;
    private final String message;
    private final Integer order;

    /**
     * 使用显式的 stage、status 和 order 创建进度事件。
     */
    public ProgressEventDto(
            String traceId,
            Instant timestamp,
            String stage,
            String status,
            String message,
            Integer order) {
        super("progress", traceId, timestamp);
        this.stage = stage;
        this.status = status;
        this.message = message;
        this.order = order;
    }

    /**
     * 根据旧式 progress 数值推导 status。
     */
    public ProgressEventDto(String traceId, Instant timestamp, String stage, String message, Integer progress) {
        this(
                traceId,
                timestamp,
                stage,
                progress != null && progress >= 100 ? "complete" : "in-progress",
                message,
                progress);
    }
}
