package com.bolt.workbench.backend.modules.chat.domain.finishreason;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 用值对象承载结束原因，避免当前阶段过早绑定 provider 或前端枚举细节。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatFinishReason {

    private String value;
}
