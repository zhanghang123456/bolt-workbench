package com.bolt.workbench.backend.contract.dto.stream;

import lombok.Getter;

import java.time.Instant;

@Getter
public class DoneEventDto extends StreamEventDto {

    private final String finishReason;
    private final Integer promptTokens;
    private final Integer completionTokens;
    private final Integer totalTokens;

    /**
     * 兼容旧调用点的最小 done 事件，usage 默认回填为 0。
     */
    public DoneEventDto(String traceId, Instant timestamp, String finishReason) {
        this(traceId, timestamp, finishReason, 0, 0, 0);
    }

    /**
     * 允许结束语义携带累计 usage，供 legacy 前端在 onFinish 中直接读取。
     */
    public DoneEventDto(
            String traceId,
            Instant timestamp,
            String finishReason,
            Integer promptTokens,
            Integer completionTokens,
            Integer totalTokens) {
        super("done", traceId, timestamp);
        this.finishReason = finishReason;
        this.promptTokens = promptTokens;
        this.completionTokens = completionTokens;
        this.totalTokens = totalTokens;
    }
}
