package com.bolt.workbench.backend.modules.chat.application;

import com.bolt.workbench.backend.contract.dto.stream.StreamEventDto;
import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.react.observation.AgentObservationSubmitCommand;
import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationAcceptResult;
import com.bolt.workbench.backend.modules.chat.stream.ChatStreamEvent;
import reactor.core.publisher.Flux;

/**
 * 对 API 层暴露统一流式聊天入口，后续由应用服务实现串联各子能力。
 */
public interface ChatApplicationService {

    /**
     * 接收归一化后的执行命令并返回流式事件骨架，不在此阶段落具体流程。
     */
    Flux<StreamEventDto> stream(ChatExecutionCommand command);

    /**
     * typed SSE v2 入口：返回标准 ChatStreamEvent，不再输出 legacy Vercel data stream part。
     */
    Flux<ChatStreamEvent> streamV2(ChatExecutionCommand command);

    /**
     * observation POST 入口：把前端执行结果交回当前 run，并继续推进等待中的 step。
     */
    AgentObservationAcceptResult submitObservation(AgentObservationSubmitCommand command);
}
