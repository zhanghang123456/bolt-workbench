package com.bolt.workbench.backend.modules.chat.application.react.dispatch;

import com.bolt.workbench.backend.modules.chat.application.react.state.AgentObservationBatch;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 将已完成 step 与 observation 重新装配成下一轮 LLM 输入消息，保持“消息为主、状态为辅”的循环。
 */
@Component
public class AgentObservationMessageAssembler {

    /**
     * 下一轮消息先补本步 assistant 决策，再追加一条结构化 observation user 消息。
     */
    public List<ChatMessage> appendObservation(
            List<ChatMessage> messages,
            String assistantDecision,
            AgentObservationBatch observationBatch,
            String observationFeedback) {
        List<ChatMessage> nextMessages = messages == null ? new ArrayList<>() : new ArrayList<>(messages);
        if (assistantDecision != null && !assistantDecision.isBlank()) {
            nextMessages.add(new ChatMessage(
                    null,
                    ChatMessageRole.ASSISTANT,
                    assistantDecision,
                    List.of(),
                    List.of(),
                    List.of(),
                    new LinkedHashMap<>()));
        }
        nextMessages.add(new ChatMessage(
                null,
                ChatMessageRole.USER,
                observationFeedback == null || observationFeedback.isBlank()
                        ? "Observation batch received."
                        : observationFeedback,
                List.of(),
                List.of(),
                List.of(),
                new LinkedHashMap<>()));
        return nextMessages;
    }
}
