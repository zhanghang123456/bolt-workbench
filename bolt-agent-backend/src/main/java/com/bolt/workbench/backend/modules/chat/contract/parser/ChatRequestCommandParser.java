package com.bolt.workbench.backend.modules.chat.contract.parser;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;

/**
 * 预留兼容请求解析边界，后续将旧请求体稳定映射为内部执行命令。
 */
public interface ChatRequestCommandParser {

    /**
     * 从外部请求对象解析出执行命令，具体字段提取逻辑留待后续任务实现。
     */
    ChatExecutionCommand parse(Object request);
}
