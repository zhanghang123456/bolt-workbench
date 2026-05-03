package com.bolt.workbench.backend.modules.chat.domain.runid;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 封装一次 Chat 运行实例标识，便于后续串联 stream、usage 与 continuation 状态。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatRunId {

    private String value;
}
