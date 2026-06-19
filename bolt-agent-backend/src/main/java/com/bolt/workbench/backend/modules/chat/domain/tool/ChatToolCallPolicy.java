package com.bolt.workbench.backend.modules.chat.domain.tool;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表示一次聊天运行的工具调用策略。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatToolCallPolicy {

    private Boolean enabled;
    private Integer maxToolCalls;
}
