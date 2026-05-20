package com.bolt.workbench.backend.modules.chat.api.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * ChatRun 取消接口响应，只暴露本次运行标识和是否已写入取消信号。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class ChatRunCancelResponseDto {

    private String runId;
    private boolean cancellationRequested;
}
