package com.bolt.workbench.backend.contract.dto.stream;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Getter;

/**
 * ProjectAction v1 结构化事件 DTO，固化最小字段。
 * 仅作为契约入口，所有业务校验/路径检查延后到 T04 校验器。
 */
@Getter
public class ProjectActionEventDto extends StreamEventDto {

    /** 协议层固定 type，对应 stream JSON `type` 字段。 */
    public static final String TYPE = "projectAction";

    /** 协议版本号，固定为 1；用于前端按 `type+version` 过滤。 */
    public static final int VERSION = 1;

    private final String runId;
    private final String artifactId;
    private final String actionId;
    private final int sequence;
    private final String event;
    private final Map<String, Object> payload;

    /**
     * 严格按契约最小字段构造；payload 允许为空，但不会被序列化为 null。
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
