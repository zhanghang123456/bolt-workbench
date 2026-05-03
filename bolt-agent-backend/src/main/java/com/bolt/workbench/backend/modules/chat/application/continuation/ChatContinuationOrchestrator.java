package com.bolt.workbench.backend.modules.chat.application.continuation;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import java.util.List;

/**
 * 收口 continuation 续写判断与 continue message 构造，避免规则散落在主编排服务。
 */
public interface ChatContinuationOrchestrator {

    /**
     * 根据当前执行状态与已输出文本，决定是否续写或因段数上限受控终止。
     */
    ContinuationPlan planNextSegment(
            ChatExecutionCommand command,
            ChatExecutionState state,
            ChatContinuationPolicy continuationPolicy,
            List<ChatMessage> messages,
            String assistantResponse);

    /**
     * continuation 计划同时承载是否续写、是否触达上限与下一段消息快照。
     */
    record ContinuationPlan(
            boolean shouldContinue,
            boolean maxSegmentsReached,
            List<ChatMessage> nextMessages) {
    }
}
