package com.bolt.workbench.backend.modules.chat.domain.tool;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 预留工具调用策略承载位，用于后续控制是否允许和最多触发多少次工具调用。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatToolCallPolicy {

    private Boolean enabled;
    private Integer maxToolCalls;
}
