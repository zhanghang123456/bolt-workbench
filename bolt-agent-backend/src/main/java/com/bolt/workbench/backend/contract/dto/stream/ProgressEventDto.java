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
     * 新协议显式区分 status 与 order，避免用单个数字字段同时表达两层语义。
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
     * 保留旧构造方式，避免非本任务范围内的调用点或测试被迫同步改造。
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
