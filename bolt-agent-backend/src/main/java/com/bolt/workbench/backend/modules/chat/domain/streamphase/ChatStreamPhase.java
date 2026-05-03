package com.bolt.workbench.backend.modules.chat.domain.streamphase;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 表达 Chat 流当前所处阶段，供 progress 与状态对象共享同一语义承载。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatStreamPhase {

    private String value;
}
