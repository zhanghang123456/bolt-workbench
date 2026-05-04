package com.bolt.workbench.backend.modules.chat.domain.run;

import java.time.OffsetDateTime;
import java.util.Map;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ChatRun usage 聚合结果，供完成态一次性落库。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ChatRunUsageRecord {

    private Long id;
    private Long runId;
    private Integer inputTokens;
    private Integer outputTokens;
    private Integer totalTokens;
    private Integer reasoningTokens;
    private Integer cachedTokens;
    private Map<String, Object> rawUsage;
    private OffsetDateTime createdAt;
}

