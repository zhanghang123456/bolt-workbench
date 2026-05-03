package com.bolt.workbench.backend.modules.chat.domain.mode;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用值对象承载 chatMode 原始语义，避免在骨架阶段提前固化枚举全集。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatMode {

    private String value;
}
