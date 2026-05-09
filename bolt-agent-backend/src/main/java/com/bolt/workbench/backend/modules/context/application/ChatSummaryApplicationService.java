package com.bolt.workbench.backend.modules.context.application;

import com.bolt.workbench.backend.modules.context.contract.parser.LegacyContextAnnotationParser;
import com.bolt.workbench.backend.modules.context.domain.ChatContextSummary;
import com.bolt.workbench.backend.modules.context.domain.ContextAnnotationSnapshot;
import com.bolt.workbench.backend.modules.context.domain.ContextMessage;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.ContextPromptTemplateIds;
import com.bolt.workbench.backend.modules.context.infrastructure.llm.LlmChatSummaryGenerator;
import com.bolt.workbench.backend.modules.llm.application.PromptTemplateApplicationService;
import com.bolt.workbench.backend.modules.llm.application.prompt.LowRiskPromptAdapter;
import com.bolt.workbench.backend.modules.llm.domain.PromptRenderContext;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplate;
import com.bolt.workbench.backend.modules.llm.domain.PromptTemplateType;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * 负责旧 summary 恢复、消息切片与 prompt 组装，再把最终生成动作委托给 LLM 适配层。
 */
@Service
public class ChatSummaryApplicationService {

    private final LegacyContextAnnotationParser legacyContextAnnotationParser;
    private final PromptTemplateApplicationService promptTemplateApplicationService;
    private final LlmChatSummaryGenerator llmChatSummaryGenerator;
    private final LowRiskPromptAdapter lowRiskPromptAdapter;

    @Autowired
    public ChatSummaryApplicationService(
            LegacyContextAnnotationParser legacyContextAnnotationParser,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LlmChatSummaryGenerator llmChatSummaryGenerator,
            LowRiskPromptAdapter lowRiskPromptAdapter) {
        this.legacyContextAnnotationParser = legacyContextAnnotationParser;
        this.promptTemplateApplicationService = promptTemplateApplicationService;
        this.llmChatSummaryGenerator = llmChatSummaryGenerator;
        this.lowRiskPromptAdapter = lowRiskPromptAdapter;
    }

    public ChatSummaryApplicationService(
            LegacyContextAnnotationParser legacyContextAnnotationParser,
            PromptTemplateApplicationService promptTemplateApplicationService,
            LlmChatSummaryGenerator llmChatSummaryGenerator) {
        this(legacyContextAnnotationParser, promptTemplateApplicationService, llmChatSummaryGenerator, null);
    }

    /**
     * 复刻旧 create-summary 主链路：恢复旧 summary、按 chatId 切片，再走统一的非流式 LLM 调用。
     */
    public ChatSummaryResult generate(ChatSummaryCommand command) {
        List<ContextMessage> sanitizedMessages = command.getSanitizedMessages() == null ? List.of() : command.getSanitizedMessages();
        ContextAnnotationSnapshot snapshot = legacyContextAnnotationParser.parse(sanitizedMessages);
        ChatContextSummary existingSummary = snapshot.getChatSummary();
        List<ContextMessage> slicedMessages = sliceMessages(sanitizedMessages, existingSummary);

        PromptTemplate promptTemplate = promptTemplateApplicationService.getRequired(ContextPromptTemplateIds.CHAT_SUMMARY);
        String systemPrompt = renderSystemPrompt(command, promptTemplate);
        String userPrompt = buildUserPrompt(existingSummary, slicedMessages);

        ChatSummaryResult summaryResult = llmChatSummaryGenerator.generate(command, systemPrompt, userPrompt);
        summaryResult.setPromptTemplateId(ContextPromptTemplateIds.CHAT_SUMMARY.value());
        summaryResult.setPromptTemplateVersion(resolveTemplateVersion(promptTemplate));
        return summaryResult;
    }

    private String renderSystemPrompt(ChatSummaryCommand command, PromptTemplate promptTemplate) {
        if (lowRiskPromptAdapter == null) {
            return promptTemplate.getContent();
        }
        PromptRenderContext context = PromptRenderContext.builder()
                .traceId(command.getRequestContext() == null ? null : command.getRequestContext().getTraceId())
                .runId(command.getRequestContext() == null ? null : command.getRequestContext().getRequestId())
                .conversationId(command.getRequestContext() == null ? null : command.getRequestContext().getConversationId())
                .provider(command.getProviderName())
                .model(command.getModelSelection() == null ? null : command.getModelSelection().getModel())
                .chatMode("summary")
                .environment("default")
                .build();
        return lowRiskPromptAdapter.render(
                ContextPromptTemplateIds.CHAT_SUMMARY,
                PromptTemplateType.CONTEXT_SUMMARY,
                context,
                Map.of(),
                promptTemplate::getContent).getContent();
    }

    /**
     * 模板缺失版本时统一返回 unknown，供上游 trace 打 warning 且不中断主流程。
     */
    private String resolveTemplateVersion(PromptTemplate promptTemplate) {
        if (promptTemplate == null || promptTemplate.getVersion() == null || promptTemplate.getVersion().isBlank()) {
            return "unknown";
        }
        return promptTemplate.getVersion();
    }

    private List<ContextMessage> sliceMessages(List<ContextMessage> messages, ChatContextSummary existingSummary) {
        if (existingSummary == null || existingSummary.getChatId() == null) {
            return messages;
        }

        int index = 0;
        for (int messageIndex = 0; messageIndex < messages.size(); messageIndex++) {
            ContextMessage message = messages.get(messageIndex);
            if (message != null && existingSummary.getChatId().equals(message.getId())) {
                index = messageIndex;
                break;
            }
        }
        return messages.subList(Math.min(index + 1, messages.size()), messages.size());
    }

    private String buildUserPrompt(ChatContextSummary existingSummary, List<ContextMessage> slicedMessages) {
        String summaryText = "";
        if (existingSummary != null && existingSummary.getSummary() != null) {
            summaryText = """
                    Below is the Chat Summary till now, this is chat summary before the conversation provided by the user 
                    you should also use this as historical message while providing the response to the user.        
                    %s
                    """.formatted(existingSummary.getSummary());
        }

        return """

                Here is the previous summary of the chat:
                <old_summary>
                %s 
                </old_summary>

                Below is the chat after that:
                ---
                <new_chats>
                %s
                </new_chats>
                ---

                Please provide a summary of the chat till now including the hitorical summary of the chat.
                """.formatted(summaryText, formatMessages(slicedMessages));
    }

    private String formatMessages(List<ContextMessage> messages) {
        return messages.stream()
                .map(message -> "---\n[" + formatRole(message) + "] " + extractTextContent(message) + "\n---")
                .reduce((left, right) -> left + "\n" + right)
                .orElse("");
    }

    private String formatRole(ContextMessage message) {
        if (message == null || message.getRole() == null) {
            return "unknown";
        }
        return message.getRole().name().toLowerCase();
    }

    private String extractTextContent(ContextMessage message) {
        if (message == null || message.getContent() == null) {
            return "";
        }
        Object content = message.getContent();
        if (content instanceof String textContent) {
            return textContent;
        }
        if (content instanceof List<?> multiPartContent) {
            for (Object item : multiPartContent) {
                if (item instanceof Map<?, ?> map && "text".equals(map.get("type")) && map.get("text") instanceof String text) {
                    return text;
                }
            }
        }
        return String.valueOf(content);
    }
}
