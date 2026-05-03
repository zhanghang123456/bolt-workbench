package com.bolt.workbench.backend.modules.chat.application.continuation;

import com.bolt.workbench.backend.modules.chat.application.command.ChatExecutionCommand;
import com.bolt.workbench.backend.modules.chat.application.state.ChatExecutionState;
import com.bolt.workbench.backend.modules.chat.domain.continuation.ChatContinuationPolicy;
import com.bolt.workbench.backend.modules.chat.domain.finishreason.ChatFinishReason;
import com.bolt.workbench.backend.modules.chat.domain.message.ChatMessage;
import com.bolt.workbench.backend.modules.chat.domain.role.ChatMessageRole;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * 按冻结规则决定 response continuation，并生成与前端兼容的 continue user message。
 */
@Component
public class DefaultChatContinuationOrchestrator implements ChatContinuationOrchestrator {

    public static final String CONTINUE_PROMPT = "Continue your prior response. IMPORTANT: Immediately begin from where you left off without any interruptions.\n"
            + "Do not repeat any content, including artifact and action tags.";
    private static final String LENGTH_FINISH_REASON = "length";

    /**
     * 仅当 finishReason=length 且未超过最大段数时续写；命中上限时返回受控终止信号。
     */
    @Override
    public ContinuationPlan planNextSegment(
            ChatExecutionCommand command,
            ChatExecutionState state,
            ChatContinuationPolicy continuationPolicy,
            List<ChatMessage> messages,
            String assistantResponse) {
        if (!isContinuationEnabled(command, continuationPolicy) || !isLengthFinishReason(state == null ? null : state.getFinishReason())) {
            return new ContinuationPlan(false, false, List.of());
        }
        if (reachedMaxSegments(state, resolveMaxSegments(command, continuationPolicy))) {
            return new ContinuationPlan(false, true, List.of());
        }
        return new ContinuationPlan(
                true,
                false,
                buildNextMessages(command, messages, assistantResponse));
    }

    private boolean isContinuationEnabled(ChatExecutionCommand command, ChatContinuationPolicy continuationPolicy) {
        if (continuationPolicy != null && continuationPolicy.getEnabled() != null) {
            return Boolean.TRUE.equals(continuationPolicy.getEnabled());
        }
        return command != null && Boolean.TRUE.equals(command.getEnableContinuation());
    }

    private boolean isLengthFinishReason(ChatFinishReason finishReason) {
        return finishReason != null
                && finishReason.getValue() != null
                && LENGTH_FINISH_REASON.equalsIgnoreCase(finishReason.getValue());
    }

    private boolean reachedMaxSegments(ChatExecutionState state, int maxSegments) {
        int completedSegments = state == null || state.getResponseSegmentCount() == null ? 0 : state.getResponseSegmentCount();
        return completedSegments >= maxSegments;
    }

    private int resolveMaxSegments(ChatExecutionCommand command, ChatContinuationPolicy continuationPolicy) {
        if (continuationPolicy != null && continuationPolicy.getMaxSegments() != null && continuationPolicy.getMaxSegments() > 0) {
            return continuationPolicy.getMaxSegments();
        }
        if (command != null && command.getMaxResponseSegments() != null && command.getMaxResponseSegments() > 0) {
            return command.getMaxResponseSegments();
        }
        return 1;
    }

    /**
     * 下一段消息只追加 assistant 已生成文本与 continue 指令，禁止重新跑 context preparation。
     */
    private List<ChatMessage> buildNextMessages(
            ChatExecutionCommand command,
            List<ChatMessage> messages,
            String assistantResponse) {
        List<ChatMessage> nextMessages = messages == null ? new ArrayList<>() : new ArrayList<>(messages);
        nextMessages.add(new ChatMessage(
                null,
                ChatMessageRole.ASSISTANT,
                assistantResponse,
                List.of(),
                List.of(),
                List.of(),
                new LinkedHashMap<>()));
        nextMessages.add(new ChatMessage(
                null,
                ChatMessageRole.USER,
                formatContinueMessage(command),
                List.of(),
                List.of(),
                List.of(),
                new LinkedHashMap<>()));
        return nextMessages;
    }

    private String formatContinueMessage(ChatExecutionCommand command) {
        String model = command == null || command.getModelSelection() == null || command.getModelSelection().getModel() == null
                ? ""
                : command.getModelSelection().getModel();
        String provider = command == null || command.getProviderName() == null ? "" : command.getProviderName();
        return "[Model: " + model + "]\n\n[Provider: " + provider + "]\n\n" + CONTINUE_PROMPT;
    }
}
