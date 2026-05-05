package com.bolt.workbench.backend.modules.chat.domain.run;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ChatRun 的领域持久化载体，仅承载业务语义字段。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatRunRecord {

    private Long id;
    private Long conversationId;
    private Long requestMessageId;
    private Long assistantMessageId;
    private Long contextSnapshotId;
    private String provider;
    private String model;
    private String status;
    private String mode;
    private OffsetDateTime createdAt;
    private OffsetDateTime startedAt;
    private OffsetDateTime contextPreparedAt;
    private OffsetDateTime firstTokenAt;
    private OffsetDateTime finishedAt;
    private String finishReason;
    private String errorCode;
    private String errorMessage;
    private String errorDetail;
    private String traceId;
    private Map<String, Object> requestMetadata;
    private Map<String, Object> runtimeOptions;
    private Map<String, Object> extra;
}

