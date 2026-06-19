package com.bolt.workbench.backend.contract.dto.stream;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;

/**
 * ProjectAction 结构化事件 DTO。
 */
@Getter
public class ProjectActionEventDto extends StreamEventDto {

    /** 协议层固定 type，对应 stream JSON `type` 字段。 */
    public static final String TYPE = "projectAction";

    /** 事件版本号，供接收方区分 payload 结构。 */
    public static final int VERSION = 1;

    private final String runId;
    private final String artifactId;
    private final String actionId;
    private final int sequence;
    private final String event;
    private final Map<String, Object> payload;

    /**
     * 使用给定字段创建事件，并确保 payload 至少为空 map。
     */
    public ProjectActionEventDto(
            String traceId,
            Instant timestamp,
            String runId,
            String artifactId,
            String actionId,
            int sequence,
            String event,
            Map<String, Object> payload) {
        super("projectAction", traceId, timestamp);
        this.runId = runId;
        this.artifactId = artifactId;
        this.actionId = actionId;
        this.sequence = sequence;
        this.event = event;
        this.payload = payload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(payload);
    }
}
