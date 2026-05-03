package com.bolt.workbench.backend.modules.chat.domain.continuation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 承载 continuation 相关的最小策略参数，避免续写规则散落在应用层裸字段中。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatContinuationPolicy {

    private Boolean enabled;
    private Integer maxSegments;
}
